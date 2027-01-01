package com.xfm.typecho

import android.app.Application
import android.content.Context
import com.xfm.typecho.data.SiteStore
import com.xfm.typecho.data.TypechoApi
import com.xfm.typecho.data.update.UpdateChecker

/** 手工依赖容器，避免引入 DI 框架。 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val siteStore: SiteStore = SiteStore(appContext)
    val api: TypechoApi = TypechoApi()
    val updateChecker: UpdateChecker = UpdateChecker()
}

class TypechoApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
