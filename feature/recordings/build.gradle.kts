plugins {
	alias(libs.plugins.recorderapp.android.library)
	alias(libs.plugins.recorderapp.hilt)
	alias(libs.plugins.recorderapp.compose.compiler)
}

android {
	namespace = "com.eva.feature_recordings"
	defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }

	buildFeatures {
		compose = true
	}
}


dependencies {
	androidTestImplementation(platform(libs.androidx.compose.bom))
	androidTestImplementation(libs.androidx.runner)
	androidTestImplementation(libs.androidx.ui.test.junit4)
	debugImplementation(libs.androidx.ui.test.manifest)

    implementation(project(":data:cloud"))
	//navigation
	implementation(libs.androidx.navigation.compose)
	implementation(libs.androidx.hilt.navigation.compose)
	//icons
	implementation(libs.androidx.icons.extended)

	implementation(project(":core:ui"))
	implementation(project(":core:utils"))

	implementation(project(":data:categories"))
	implementation(project(":data:recordings"))
	implementation(project(":data:use_case"))
	implementation(project(":data:interactions"))

	implementation(project(":feature:categories"))
}
