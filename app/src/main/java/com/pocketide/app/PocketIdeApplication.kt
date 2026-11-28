package com.pocketide.app

import android.app.Application
import com.pocketide.di.AppContainer

/** Application entry point: builds the single dependency container used by the ViewModels. */
class PocketIdeApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
