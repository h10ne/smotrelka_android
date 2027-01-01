package io.github.h10ne.smotrelka

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import io.github.h10ne.smotrelka.data.Video
import io.github.h10ne.smotrelka.ui.App

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    private val wantsPictureInPicture get() = vm.settings.pictureInPicture && vm.player.isPlaying

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            App(vm)
            LaunchedEffect(wantsPictureInPicture, vm.player.aspect) {
                // С Android 12 система сама открывает мини-окно, раньше это делает onUserLeaveHint
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setPictureInPictureParams(params().setAutoEnterEnabled(wantsPictureInPicture).build())
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // Разрешение на уведомления могли изменить в настройках Android
        vm.updateChecks()
    }

    private fun handle(intent: Intent) {
        // Из списка недавних приложений приходит старое намерение, второй раз его не выполняем
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        vm.openLink(intent.data)
        val video = intent.getStringExtra(EXTRA_VIDEO) ?: return
        vm.play(Video(video, title = intent.getStringExtra(EXTRA_TITLE).orEmpty()))
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && wantsPictureInPicture) {
            enterPictureInPictureMode(params().build())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.inPictureInPicture = isInPictureInPictureMode
        // Мини-окно закрыли крестиком, а не развернули обратно
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            vm.player.player?.pause()
        }
    }

    private fun params(): PictureInPictureParams.Builder {
        // Система принимает пропорции только от 1:2.39 до 2.39:1
        val aspect = vm.player.aspect.coerceIn(0.42f, 2.38f)
        return PictureInPictureParams.Builder().setAspectRatio(Rational((aspect * 1000).toInt(), 1000))
    }
}
