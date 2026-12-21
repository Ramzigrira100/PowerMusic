package com.powermusic.proanalysis.viewmodel

import android.app.Application
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.view.Window
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.powermusic.audio.AudioFxEngine
import com.powermusic.proanalysis.dsp.AudioAnalyzer
import com.powermusic.proanalysis.model.ProAnalysisUiState
import com.powermusic.proanalysis.ui.NeuroBassLabView
import com.powermusic.proanalysis.ui.ProAnalysisDashboardView
import com.powermusic.proanalysis.ui.ProAnalysisInlineSectionView
import kotlinx.coroutines.flow.StateFlow

/**
 * Exposes the single immutable [ProAnalysisUiState] StateFlow from [AudioAnalyzer]
 * cleanly separated from the UI layer.
 */
class ProAnalysisViewModel(application: Application) : AndroidViewModel(application) {

    private val analyzer: AudioAnalyzer = AudioFxEngine.getInstance().getProAudioAnalyzer(application)
    val uiState: StateFlow<ProAnalysisUiState> = analyzer.uiState

    private var activeClients = 0

    fun setUiVisible(visible: Boolean) {
        if (visible) {
            if (activeClients == 0) analyzer.addCollector()
            activeClients++
        } else {
            if (activeClients > 0) {
                activeClients--
                if (activeClients == 0) analyzer.removeCollector()
            }
        }
    }

    fun resetUnderruns() {
        analyzer.resetUnderruns()
    }

    override fun onCleared() {
        if (activeClients > 0) {
            activeClients = 0
            analyzer.removeCollector()
        }
        super.onCleared()
    }
}

/**
 * Interop bridge allowing Java MainActivity & XML layouts to embed the native Android
 * Pro Analysis section or launch the dedicated full-screen Pro Analysis / NeuroBass Lab consoles.
 */
object ProAnalysisViewBridge {

    @JvmStatic
    fun bindInlineSection(
        context: Context,
        inlineView: ProAnalysisInlineSectionView,
        onOpenFullScreen: Runnable
    ) {
        bindInlineSection(context, inlineView, onOpenFullScreen, null)
    }

    @JvmStatic
    fun bindInlineSection(
        context: Context,
        inlineView: ProAnalysisInlineSectionView,
        onOpenFullScreen: Runnable,
        onOpenNeuroBassLab: Runnable?
    ) {
        val owner = context as? ViewModelStoreOwner
            ?: error("ProAnalysisViewBridge.bindInlineSection requires a ComponentActivity / ViewModelStoreOwner context")
        val vm = ViewModelProvider(owner)[ProAnalysisViewModel::class.java]
        inlineView.bind(
            viewModel = vm,
            onOpenFullScreen = { onOpenFullScreen.run() },
            onOpenNeuroBassLab = onOpenNeuroBassLab?.let { cb -> { cb.run() } }
        )
    }

    @JvmStatic
    fun createFullScreenDialog(context: Context): Dialog =
        createFullScreenDialog(context, null)

    @JvmStatic
    fun createFullScreenDialog(context: Context, onOpenNeuroBassLab: Runnable?): Dialog {
        val owner = context as? ViewModelStoreOwner
            ?: error("ProAnalysisViewBridge.createFullScreenDialog requires a ComponentActivity / ViewModelStoreOwner context")
        val vm = ViewModelProvider(owner)[ProAnalysisViewModel::class.java]
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dashboardView = ProAnalysisDashboardView(
            context = context,
            viewModel = vm,
            onClose = { dialog.dismiss() },
            onOpenNeuroBassLab = onOpenNeuroBassLab?.let { cb ->
                {
                    dialog.dismiss()
                    cb.run()
                }
            }
        )
        dialog.setContentView(
            dashboardView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        dialog.window?.let { win ->
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            win.setBackgroundDrawable(ColorDrawable(Color.parseColor("#060913")))
            WindowCompat.setDecorFitsSystemWindows(win, false)
        }
        return dialog
    }

    @JvmStatic
    fun createNeuroBassLabDialog(
        context: Context,
        onOpenSettings: Runnable?,
        onAiOptimized: Runnable?
    ): Dialog {
        val owner = context as? ViewModelStoreOwner
            ?: error("ProAnalysisViewBridge.createNeuroBassLabDialog requires a ComponentActivity / ViewModelStoreOwner context")
        val vm = ViewModelProvider(owner)[ProAnalysisViewModel::class.java]
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val labView = NeuroBassLabView(
            context = context,
            viewModel = vm,
            onClose = { dialog.dismiss() },
            onOpenSettings = onOpenSettings?.let { cb ->
                {
                    dialog.dismiss()
                    cb.run()
                }
            },
            onAiOptimized = onAiOptimized?.let { cb -> { cb.run() } }
        )
        dialog.setContentView(
            labView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        dialog.window?.let { win ->
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            win.setBackgroundDrawable(ColorDrawable(Color.parseColor("#050508")))
            WindowCompat.setDecorFitsSystemWindows(win, false)
        }
        return dialog
    }
}
