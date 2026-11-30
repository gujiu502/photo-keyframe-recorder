package com.eva.recorder.data

import android.Manifest
import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.PermissionChecker
import com.eva.datastore.domain.repository.RecorderAudioSettingsRepo
import com.eva.location.domain.repository.LocationProvider
import com.eva.recorder.data.reader.MediaRecorderAmplitudeReader
import com.eva.recorder.domain.VoiceRecorder
import com.eva.recorder.domain.exceptions.RecorderNotConfiguredException
import com.eva.recorder.domain.models.RecordedPoint
import com.eva.recorder.domain.models.RecorderState
import com.eva.recorder.domain.stopwatch.RecorderStopWatch
import com.eva.recordings.domain.provider.RecorderFileProvider
import com.eva.utils.RecorderConstants
import com.eva.utils.tryWithLock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalTime
import java.io.File
import java.io.IOException

private const val TAG = "VOICE_RECORDER"

@OptIn(ExperimentalCoroutinesApi::class)
internal class VoiceRecorderImpl(
	private val context: Context,
	private val fileProvider: RecorderFileProvider,
	private val settings: RecorderAudioSettingsRepo,
	private val locationProvider: LocationProvider,
	private val sessions: com.eva.database.SessionStore,
	private val liveSpeech: com.eva.transcription.LiveCapturePort,
	private val pcmFactory: PcmSourceFactory = PcmSourceFactory { rate, channels -> AndroidPcmSource(rate, channels) },
) : VoiceRecorder {

	private val sampleTime = RecorderConstants.AMPS_READ_DELAY_RATE

	private val _stopWatch = RecorderStopWatch(delayTime = sampleTime)

	@Volatile private var _pcm: PcmCaptureEngine? = null
    @Volatile private var _lastPcmPosition: Long? = null
    private var _activeMime = "audio/mp4"
    private fun positionMs() = _pcm?.positionMs ?: _lastPcmPosition ?: _stopWatch.currentPositionMs()
    init { sessions.position = ::positionMs }

	private val _pcmReader by lazy {
		MediaRecorderAmplitudeReader(
			amplitude = { _pcm?.peak ?: _recorder?.maxAmplitude ?: 0 },
			position = ::positionMs,
		)
	}

	private var _recorder: MediaRecorder? = null

	@Volatile
	private var _recordingFile: File? = null

	// locks ensures an operation complete before another operation can start
	private val _lock = Mutex(false)

	private val _hasRecordPermission: Boolean
		get() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
				PermissionChecker.PERMISSION_GRANTED

	override val recorderState: StateFlow<RecorderState>
		get() = _stopWatch.recorderState

	override val recorderTimer: StateFlow<LocalTime>
		get() = _stopWatch.elapsedTime

	override val dataPoints: Flow<List<RecordedPoint>>
		get() = _stopWatch.recorderState
			.flatMapLatest(_pcmReader::readAmplitudeBuffered)

	override val errors = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)
	private val errorListener = MediaRecorder.OnErrorListener { _, what, extra ->
		errors.tryEmit("錄音器發生錯誤（$what/$extra），正在保留錄音與照片")
		Log.w(TAG, "SOME ERROR OCCURRED :$what CODE: $extra")
	}

	@Suppress("DEPRECATION")
	private fun createRecorder(): Boolean {
		// no perms granted
		if (!_hasRecordPermission) {
			Log.i(TAG, "NO RECORD PERMISSION FOUND")
			return false
		}
		// recorder already set
		if (_recorder != null) {
			Log.i(TAG, "RECORDER ALREADY INITIATED")
			return false
		}
		// set recorder
		_recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
			MediaRecorder(context)
		else MediaRecorder()

		_recorder?.setOnErrorListener(errorListener)
		_recorder?.setOnInfoListener { _, what, _ ->
			if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED)
				errors.tryEmit("已達到系統錄音限制，正在保存錄音與照片")
		}
		Log.d(TAG, "CREATED RECORDER AND AMPLITUDE SUCCESSFULLY")
		return true
	}

	/**
	 * Creates the file uri in which the audio to be recorded and initiate
	 * the recorder parameters
	 */
	private suspend fun initiateRecorderParams() = coroutineScope {

		if (_recorder == null) {
			val isSuccess = createRecorder()
			if (!isSuccess) return@coroutineScope
		}

		val audioSettings = settings.audioSettings()
		val format = RecordFormats.fromEncoder(audioSettings.encoders)
        _activeMime = format.mimeType
		val quality = audioSettings.quality
		val channelCount = if (audioSettings.enableStereo) 2 else 1

		// recorder should be ready by now
		val recorder = _recorder ?: return@coroutineScope

		// ensures the file is being created in a different coroutine
		val fileDeferred = async {
			fileProvider.createFileForRecording(format.fileExtension)
		}

		// location deferred for current location if available
		val locationDeferred = async {
			// if settings is enabled
			if (!audioSettings.addLocationInfoInRecording) return@async null
			// if format supports it
			if (format.outputFormat != MediaRecorder.OutputFormat.THREE_GPP && format.outputFormat != MediaRecorder.OutputFormat.MPEG_4) return@async null
			locationProvider.invoke()
		}

		Log.d(TAG, "CONCURRENTLY FETCHING LOCATION AND PREPARING FILE")
		awaitAll(locationDeferred, fileDeferred)
		Log.d(TAG, "DEFERRED CALL ARE READY")

		_recordingFile = fileDeferred.await()
		sessions.activeId.value?.let { id ->
			_recordingFile?.let { sessions.dao.audio(id, it.absolutePath, format.mimeType) }
		}

		val locationResult = locationDeferred.await()
		// log if any location error
		if (locationResult?.isFailure == true) {
			Log.w(TAG, "Location Cannot be fetched", locationResult.exceptionOrNull())
		}

		recorder.apply {
			setOutputFile(_recordingFile)
			setAudioSource(MediaRecorder.AudioSource.MIC)
			// recorder format
			setOutputFormat(format.outputFormat)
			// formater channel and sampling
			setAudioEncoder(format.encoder)
			setAudioChannels(channelCount)
			// recording quality
			setAudioSamplingRate(quality.sampleRate)
			setAudioEncodingBitRate(quality.bitRate)
			//set location can only add location to mp4 and 3gp files
			if (locationResult != null && locationResult.isSuccess) {
				val location = locationResult.getOrNull() ?: return@apply
				setLocation(
					location.latitude.toFloat(),
					location.longitude.toFloat()
				)
			}
		}
		recorder.logMetrics()
	}

	/**
	 * Method to be called when recording has been finished, and you update the file
	 * metadata
	 */
	private suspend fun updateRecordingToExternalStorage(recordingFile: File): Result<Long> {
		// update the file
		try {
			Log.d(TAG, "RECORDER FILE UPDATED")
			return fileProvider.transferFileDataToStorage(
				file = recordingFile,
				mimeType = _activeMime
			)
		} finally {
			// set recording uri to null and close the socket
			_recordingFile = null
			// resets the recorder for  next recording
			Log.d(TAG, "RESTING THE RECORDER")
			_recorder?.reset()
		}
	}

	private suspend fun stopAndDeleteFileMetaData() {
		// update the file
		try {
			val file = _recordingFile ?: return
			// non-cancellable as file should be deleted
			withContext(NonCancellable) {
				fileProvider.deleteCreatedFile(file)
				Log.d(TAG, "RECORDER FILE DELETED")
			}
		} finally {
			// set recording uri to null and close the socket
			_recordingFile = null
			// resets the recorder for  next recording
			Log.d(TAG, "RESTING THE RECORDER")
			_recorder?.reset()
		}
	}

	override suspend fun startRecording() {
		check(com.eva.database.AccountSettings(context).recordingAllowed) { "請先同意本機使用條款，並等待目前的更新安裝完成" }
		_lock.tryWithLock(this) {
			// current uri is already set cannot set it again
			if (_recordingFile != null) {
				Log.d(TAG, "CURRENT URI IS ALREADY SET")
				return@tryWithLock
			}
            val experimental = liveSpeech.consumeExperimentalRequest()
            val audioSettings = if (experimental) settings.audioSettings() else null
            if (audioSettings != null) check(!audioSettings.useBluetoothMic && !audioSettings.addLocationInfoInRecording && !audioSettings.skipSilences) {
                "實驗 PCM 只支援內建麥克風、不含定位與跳過靜音；請關閉這些設定或使用原錄音引擎"
            }
            _lastPcmPosition = null
            _stopWatch.prepare()
            val id = sessions.start()
            try {
                if (audioSettings == null) {
                    liveSpeech.attachSession(id, false)
                    initiateRecorderParams()
                    requireNotNull(_recorder).prepare()
                    requireNotNull(_recorder).start()
                } else {
                    check(_hasRecordPermission) { "尚未取得錄音授權" }
                    check(_pcm == null)
                    _recorder?.release(); _recorder = null
                    val rate = audioSettings.quality.sampleRate
                    val channels = if (audioSettings.enableStereo) 2 else 1
                    val file = fileProvider.createFileForRecording(".wav")
                    _recordingFile = file; _activeMime = "audio/wav"
                    sessions.dao.audio(id, file.absolutePath, _activeMime)
                    val source = pcmFactory.create(rate, channels)
                    val engine = try { PcmCaptureEngine(file, rate, channels, source,
                        { samples, count, frame -> liveSpeech.offerPcm(id, rate, channels, frame, samples, count) },
                        { errors.tryEmit("實驗 PCM 錄音出現錯誤，正嘗試保存已錄資料") }) }
                    catch (e: Exception) { source.close(); throw e }
                    _pcm = engine
                    liveSpeech.attachSession(id, true)
                    engine.start()
                }
                _stopWatch.startOrResume()
            } catch (e: Exception) {
                runCatching { _pcm?.close() }; liveSpeech.attachSession(null, false); throw e
            }
		}
	}

	override suspend fun stopRecording(): Result<Long> {
		// staring an operation lock it
		return _lock.withLock(this) {
			val file = _recordingFile ?: return Result.failure(RecorderNotConfiguredException())
            val id = sessions.activeId.value
            val metadata = runCatching { id?.let { sessions.dao.state(it, "FINALIZING", positionMs()) } }
            _stopWatch.stop()
            try {
                val pcm = _pcm
                if (pcm != null) {
                    pcm.close(); _lastPcmPosition = pcm.positionMs; _pcm = null
                    check(pcm.frames > 0) { "沒有有效 PCM 音訊；已保留原件" }
                    id?.let { sessions.dao.state(it, "FINALIZING", positionMs()) }
                } else requireNotNull(_recorder).stop()
            } finally { liveSpeech.attachSession(null, false) }
            metadata.getOrThrow()
            updateRecordingToExternalStorage(file)
		}
	}

	override suspend fun pauseRecording() {
		_lock.tryWithLock(this) {
			try {
				//pause recorder
				Log.d(TAG, "STOPWATCH PAUSED")
				_pcm?.pause() ?: _recorder?.pause()
				_stopWatch.pause()
				sessions.activeId.value?.let { sessions.dao.state(it, "PAUSED", positionMs()) }
				Log.d(TAG, "RECORDER PAUSED")
			} catch (e: IOException) {
				e.printStackTrace()
			}
		}
	}

	override suspend fun resumeRecording() {
		_lock.tryWithLock(this) {
			try {
				//resume stopwatch
				Log.d(TAG, "STOPWATCH RESUMED")
				_pcm?.start() ?: _recorder?.resume()
				_stopWatch.startOrResume()
				sessions.activeId.value?.let { sessions.dao.state(it, "ACTIVE", positionMs()) }
				Log.d(TAG, "RECORDER RESUMED")
			} catch (e: IOException) {
				e.printStackTrace()
			}
		}
	}

	override suspend fun cancelRecording() {
		// if it's holding the lock don't do anything
		_lock.tryWithLock(this) {
			try {
				// cancel the timer watch
				Log.d(TAG, "STOPWATCH STOPPED")
				_stopWatch.cancel()
				//stop the ongoing recording
				Log.d(TAG, "RECORDER STOPPED")
				if (_pcm != null) { requireNotNull(_pcm).close(); _pcm = null } else runCatching { _recorder?.stop() }
                liveSpeech.attachSession(null, false)
				// delete the current recording
				stopAndDeleteFileMetaData()
				sessions.activeId.value?.let { sessions.discard(it) }
				Log.d(TAG, "RECORDER STOPPED")
			} catch (e: Exception) {
				e.printStackTrace()
			}
		}
	}

	override fun releaseResources() {
		try {
			// An interrupted recording must remain available to recovery.
            runCatching { _pcm?.close() }; _pcm = null
            liveSpeech.attachSession(null, false)
			sessions.activeId.value = null
		} finally {
			//set recording file to null
			_recordingFile = null
			//set buffer reader to null
			// clear the recorder resources
			Log.d(TAG, "RELEASE RECORDER")
			_recorder?.release()
			_recorder = null
			// resetting the stopwatch
			Log.d(TAG, "RESETTING STOPWATCH")
			_stopWatch.reset()
		}
	}
}

private fun MediaRecorder.logMetrics() {
	val currentMetrics = metrics ?: return
	val bitrate = currentMetrics.getInt(MediaRecorder.MetricsConstants.AUDIO_BITRATE)
	val sampleRte = currentMetrics.getInt(MediaRecorder.MetricsConstants.AUDIO_SAMPLERATE)
	val channel = currentMetrics.getInt(MediaRecorder.MetricsConstants.AUDIO_CHANNELS)
	Log.i(TAG, "RECORDER METRICS AFTER CONFIGURATION")
	Log.i(TAG, "SAMPLING RATE : $sampleRte")
	Log.i(TAG, "ENCODING BIT RATE : $bitrate")
	Log.i(TAG, "CHANNEL COUNT :$channel")

}
