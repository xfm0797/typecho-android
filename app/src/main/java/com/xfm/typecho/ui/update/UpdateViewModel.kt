package com.xfm.typecho.ui.update

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xfm.typecho.data.update.UpdateCheckResult
import com.xfm.typecho.data.update.UpdateChecker
import com.xfm.typecho.data.update.UpdateInfo
import com.xfm.typecho.util.canInstallUnknownApps
import com.xfm.typecho.util.friendlyMessage
import com.xfm.typecho.util.startApkInstall
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class UpdateUiState(
    val checking: Boolean = false,
    val info: UpdateInfo? = null,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val downloadedFile: File? = null,
    val needInstallPermission: Boolean = false
)

class UpdateViewModel(
    private val checker: UpdateChecker,
    private val appContext: Context,
    private val currentVersionCode: Int
) : ViewModel() {

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("typecho_update", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()
    private var job: Job? = null

    /** 启动时自动检查：6 小时内不重复，用户跳过的版本不再自动提示。 */
    fun autoCheck() {
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (now - last < AUTO_CHECK_INTERVAL_MS) return
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
        check(manual = false)
    }

    fun check(manual: Boolean) {
        if (_state.value.checking || _state.value.downloading) return
        job = viewModelScope.launch {
            _state.value = UpdateUiState(checking = true)
            try {
                when (val result = checker.check(currentVersionCode)) {
                    UpdateCheckResult.UpToDate -> {
                        _state.value = UpdateUiState(
                            toastMessage = if (manual) "已是最新版本" else null
                        )
                    }
                    is UpdateCheckResult.Available -> {
                        val skipped = prefs.getInt(KEY_SKIPPED_CODE, -1) == result.info.versionCode
                        _state.value = if (!manual && skipped) {
                            UpdateUiState()
                        } else {
                            UpdateUiState(info = result.info)
                        }
                    }
                }
            } catch (e: Exception) {
                _state.value = UpdateUiState(
                    toastMessage = if (manual) "检查更新失败：${e.friendlyMessage()}" else null
                )
            }
        }
    }

    fun download() {
        val info = _state.value.info ?: return
        if (_state.value.downloading) return
        job = viewModelScope.launch {
            _state.value = _state.value.copy(
                downloading = true, progress = 0, errorMessage = null, needInstallPermission = false
            )
            try {
                val target = File(
                    File(appContext.cacheDir, "update"),
                    "typecho-android-v${info.versionName}.apk"
                )
                val file = checker.downloadApk(info, target) { percent ->
                    _state.value = _state.value.copy(progress = percent)
                }
                installDownloaded(file)
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    downloading = false,
                    errorMessage = "下载失败：${e.friendlyMessage()}"
                )
            }
        }
    }

    /** 从「安装未知应用」设置页返回后，用户再次点击安装时调用。 */
    fun installDownloaded(file: File? = _state.value.downloadedFile) {
        if (file == null || !file.isFile) return
        if (!canInstallUnknownApps(appContext)) {
            _state.value = _state.value.copy(
                downloading = false, downloadedFile = file, needInstallPermission = true
            )
            return
        }
        val started = startApkInstall(appContext, file)
        _state.value = if (started) {
            UpdateUiState()
        } else {
            _state.value.copy(
                downloading = false,
                downloadedFile = file,
                errorMessage = "无法调起系统安装器，请检查安装权限后重试"
            )
        }
    }

    fun skipThisVersion() {
        _state.value.info?.let { info ->
            prefs.edit().putInt(KEY_SKIPPED_CODE, info.versionCode).apply()
        }
        dismiss()
    }

    fun dismiss() {
        job?.cancel()
        _state.value = UpdateUiState()
    }

    fun clearToast() {
        _state.value = _state.value.copy(toastMessage = null)
    }

    companion object {
        private const val AUTO_CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
        private const val KEY_LAST_CHECK = "last_auto_check"
        private const val KEY_SKIPPED_CODE = "skipped_version_code"
    }
}
