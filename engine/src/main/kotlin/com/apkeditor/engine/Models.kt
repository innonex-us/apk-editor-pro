package com.apkeditor.engine

data class QuickEdit(
    val label: String? = null,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Int? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val debuggable: Boolean? = null,
    val allowBackup: Boolean? = null,
    val extractNativeLibs: Boolean? = null,
    val addPermissions: List<String> = emptyList(),
    val removePermissions: List<String> = emptyList(),
    val removeActivityNameContains: List<String> = emptyList(),
    val iconFile: java.io.File? = null,
)

data class ApkReport(
    val path: String,
    val packageName: String?,
    val versionName: String?,
    val versionCode: Int?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val label: String?,
    val debuggable: Boolean,
    val allowBackup: Boolean?,
    val extractNativeLibs: Boolean?,
    val permissions: List<PermissionNote>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
    val abis: List<AbiNote>,
    val schemes: List<String>,
    val verified: Boolean,
    val certSha256: List<String>,
    val certSubjects: List<String>,
    val verifyErrors: List<String>,
    val fileCount: Int,
    val sizeBytes: Long,
    val riskScore: Int,
    val trackers: List<String>,
    val secrets: List<SecretHit>,
    val network: NetworkSurface,
    val obfuscatedResourceNames: Int,
)

data class PermissionNote(
    val name: String,
    val level: String,
    val weight: Int,
)

data class AbiNote(
    val abi: String,
    val files: Int,
    val bytes: Long,
)

data class SecretHit(
    val kind: String,
    val value: String,
    val where: String,
)

data class NetworkSurface(
    val usesCleartext: Boolean?,
    val networkSecurityConfig: String?,
    val urls: List<String>,
)

data class CompareReport(
    val leftName: String,
    val rightName: String,
    val onlyLeft: List<String>,
    val onlyRight: List<String>,
    val changed: List<String>,
    val same: Int,
    val manifestDiffs: List<String>,
    val smaliChanged: List<String> = emptyList(),
)

data class PatchRecipe(
    val id: String,
    val name: String,
    val description: String,
    val glob: String,
    val find: String,
    val replace: String,
    val regex: Boolean,
)

data class SmaliHit(
    val file: String,
    val line: Int,
    val text: String,
)

data class ElfSymbol(
    val name: String,
    val bind: String,
)

data class NativeLib(
    val path: String,
    val abi: String,
    val bytes: Long,
    val symbols: List<ElfSymbol>,
    val note: String?,
)

data class BuildStage(
    val name: String,
    val detail: String,
)
