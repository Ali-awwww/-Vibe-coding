package com.example.domain.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "github_connections")
@Serializable
data class GitHubConnection(
    @PrimaryKey val userId: String = "",
    val accessToken: String = "", // Encrypted
    val refreshToken: String? = null,
    val expiresAt: Long? = null,
    val username: String = "",
    val avatarUrl: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "repository_mappings")
@Serializable
data class RepositoryMapping(
    @PrimaryKey val applicationId: String = "",
    val projectId: String = "",
    val repoOwner: String = "",
    val repoName: String = "",
    val defaultBranch: String = "main",
    val lastSyncSha: String? = null,
    val lastSyncedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class GitHubRepo(
    val id: Long,
    val name: String,
    val fullName: String,
    val owner: GitHubOwner,
    val description: String?,
    val defaultBranch: String
)

@Serializable
data class GitHubOwner(
    val login: String,
    val avatarUrl: String
)

@Serializable
data class GitHubBranch(
    val name: String,
    val isProtected: Boolean
)

/** حالة فحص بناء طلب الدمج كما يبلغها GitHub، دون أي تخمين. */
enum class PrBuildState { RUNNING, PASSED, FAILED, UNKNOWN }

/** معاينة ما سيُرفع فعلاً، تُعرض للمستخدم قبل التأكيد. */
data class FixUploadPreview(
    val repoFullName: String,
    val baseBranch: String,
    val branchName: String,
    val filePath: String,
    val summary: String
)

/**
 * اشتقاق حالة البناء من فحوصات GitHub: لا فحوصات = غير معروف،
 * أي فحص لم يكتمل = جارٍ، أي فشل/إلغاء/انتهاء مهلة = فشل،
 * والباقي (نجاح/محايد/تخطٍّ) = نجح.
 */
fun derivePrBuildState(checks: List<Pair<String, String?>>): PrBuildState {
    if (checks.isEmpty()) return PrBuildState.UNKNOWN
    if (checks.any { it.first != "completed" }) return PrBuildState.RUNNING
    val failed = setOf("failure", "cancelled", "timed_out", "action_required", "startup_failure")
    if (checks.any { it.second in failed }) return PrBuildState.FAILED
    return PrBuildState.PASSED
}

@Serializable
data class GitHubFileContent(
    val path: String,
    val content: String, // Base64 encoded or raw if small
    val encoding: String = "utf-8",
    val sha: String
)
