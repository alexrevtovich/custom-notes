package app.pocketnotes

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

/**
 * A launcher start shows the tabs. A share starts its own instance with its own draft,
 * which finishes after saving or canceling to return to the previous app.
 */
class MainActivity : ComponentActivity() {
    val model: AppViewModel by viewModels()

    /** A share can be delivered to an open instance; give it its own so drafts stay separate. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Intent.ACTION_SEND) return
        try {
            startActivity(Intent(intent).setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: SecurityException) {
            model.message = "Couldn't read the shared item"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = intent.action == Intent.ACTION_SEND
        if (shared) model.receive(intent)
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                App(model, shared, ::finish)
            }
        }
    }
}
