package com.eva.cloud

import org.junit.Assert.*
import org.junit.Test
import java.net.URL

class PrivateGitHubTest {
    @Test fun repoMustBeExplicitPrivateIndependentPinned() {
        val name = "owner/lecture-backup"
        assertTrue(PrivateGitHub.validRepo(name))
        for (invalid in listOf("https://github.com/owner/repo", "owner/../repo", "owner/..", "owner/repo?x", "@evil/backup")) assertFalse(PrivateGitHub.validRepo(invalid))
        assertTrue(PrivateGitHub.matchesPrivateRepo(name, name, true, "private", false, true, 42, 42))
        assertFalse(PrivateGitHub.matchesPrivateRepo(name, name, false, "public", false, true, 42, 42))
        assertFalse(PrivateGitHub.matchesPrivateRepo(name, name, true, "internal", false, true, 42, 42))
        assertFalse(PrivateGitHub.matchesPrivateRepo(name, name, true, "private", true, true, 42, 42))
        assertFalse(PrivateGitHub.matchesPrivateRepo(name, name, true, "private", false, true, 43, 42))
        assertFalse(PrivateGitHub.matchesPrivateRepo(name, "owner/other", true, "private", false, true, 42, 42))
    }
    @Test fun onlyExactTrustedHttpsAssetHosts() {
        assertTrue(PrivateGitHub.isAssetRedirect(URL("https://release-assets.githubusercontent.com/example")))
        for (bad in listOf("http://release-assets.githubusercontent.com/x", "https://evil.invalid/x", "https://release-assets.githubusercontent.com.evil.invalid/x", "https://name@release-assets.githubusercontent.com/x", "https://release-assets.githubusercontent.com:444/x")) assertFalse(PrivateGitHub.isAssetRedirect(URL(bad)))
    }
    @Test fun assetDedupRequiresUploadedStateDigestAndLength() {
        val sha = "sha256:" + "a".repeat(64)
        assertTrue(PrivateGitHub.matchesBackupAsset("uploaded", 500, 500, sha, sha))
        assertFalse(PrivateGitHub.matchesBackupAsset("starter", 500, 500, sha, sha))
        assertFalse(PrivateGitHub.matchesBackupAsset("uploaded", 499, 500, sha, sha))
        assertFalse(PrivateGitHub.matchesBackupAsset("uploaded", 500, 500, "", sha))
        assertFalse(PrivateGitHub.matchesBackupAsset("uploaded", 500, 500, "sha256:" + "b".repeat(64), sha))
    }
}
