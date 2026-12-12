package city.bengaluru.mapviewer

import android.app.Application

class MapApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // No WebView pre-warming on background thread to avoid Looper issues
        // WebView is created on the main UI thread in MapActivity.createMap()
    }
}