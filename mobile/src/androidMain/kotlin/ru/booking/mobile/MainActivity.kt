package ru.booking.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val model = viewModel {
                val http = HttpClient(OkHttp) {
                    configureBookingHttp()
                    engine { config { retryOnConnectionFailure(false) } }
                }
                val settings = applicationContext.getSharedPreferences("connection", MODE_PRIVATE)
                val defaultAddress = if (BuildConfig.DEBUG) "http://10.0.2.2:8080" else ""
                val address = settings.getString("serverAddress", defaultAddress) ?: defaultAddress
                BookingViewModel(BookingApi(http), address, BuildConfig.DEBUG) {
                    settings.edit().putString("serverAddress", it).apply()
                }
            }
            BackHandler(enabled = model.canGoBack || model.busy) { model.goBack() }
            BookingApp(model)
        }
    }
}
