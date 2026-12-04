package com.aegimobile.studio

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import android.app.Dialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.PlayerView
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.type.AssRenderType
import io.github.peerless2012.ass.media.kt.buildWithAssSupport
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger

@OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {
    private lateinit var store: ProjectStore
    private var project: ProjectMeta? = null
    private var document: AssDocument? = null
    private var selectedEvent = -1
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var eventAdapter: AssEventAdapter? = null
    private var eventSearchQuery: String = ""
    private var dirty = false
    private val undoStates = java.util.ArrayDeque<String>()
    private val redoStates = java.util.ArrayDeque<String>()
    private var seekBar: SeekBar? = null
    private var audioAnalysisView: AudioAnalysisView? = null
    private var audioAnalysisResult: AudioAnalysisResult? = null
    private var analyzedMediaUri: String? = null
    private var activeMediaUri: String? = null
    private var frameDurationMs: Long? = null
    private var playbackPositionText: TextView? = null
    private var userSeeking = false
    private val audioAnalysisExecutor = Executors.newSingleThreadExecutor()
    private var analysisTask: Future<*>? = null
    private val analysisGeneration = AtomicInteger(0)
    private val uiHandler = Handler(Looper.getMainLooper())
    private val playbackTicker = object : Runnable {
        override fun run() {
            val active = player
            if (active != null) {
                val duration = active.duration
                if (duration > 0L && !userSeeking) {
                    seekBar?.progress = ((active.currentPosition.coerceAtLeast(0L) * 1000L) / duration).toInt().coerceIn(0, 1000)
                    playbackPositionText?.text = "${formatClock(active.currentPosition)} / ${formatClock(duration)}"
                } else playbackPositionText?.text = formatClock(active.currentPosition)
                audioAnalysisView?.setPlayhead(active.currentPosition)
                uiHandler.postDelayed(this, 60L)
            }
        }
    }
    private var timeStart: EditText? = null
    private var timeEnd: EditText? = null
    private var eventText: EditText? = null
    private var shiftInput: EditText? = null
    private var statusText: TextView? = null
    private var projectInfoText: TextView? = null
    private var eventMetrics: TextView? = null
    private var eventHeaderText: TextView? = null
    private var eventStyle: EditText? = null
    private var eventActor: EditText? = null
    private var eventEffect: EditText? = null
    private var eventLayer: EditText? = null
    private var eventsSectionView: View? = null
    private var shiftSectionView: View? = null
    private var linePlaybackStopper: Runnable? = null

    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importSubtitle(uri)
    }
    private val mediaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) attachMedia(uri)
    }
    private val luaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importLua(uri)
    }
    private val fontPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFont(uri)
    }
    private val mediaFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val meta = project
        if (uri != null && meta != null) {
            runIo {
                try {
                    val updated = store.autoAssociateMedia(meta, uri)
                    runOnUiThread {
                        if (updated == null) toast("No encontré vídeo o audio con el mismo nombre base en esa carpeta.")
                        else {
                            project = updated
                            updated.mediaUri?.let { startPlayback(Uri.parse(it)) }
                            toast("Multimedia asociada automáticamente: ${updated.mediaUri?.substringAfterLast('/')}")
                            renderEditor()
                        }
                    }
                } catch (error: Exception) {
                    showError(error.message ?: "No se pudo analizar la carpeta")
                }
            }
        }
    }
    private val saveAssPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) exportTo(uri, false)
    }
    private val saveSrtPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) exportTo(uri, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        renderHub()
    }

    override fun onResume() {
        super.onResume()
        if (player != null) uiHandler.post(playbackTicker)
    }

    override fun onStop() {
        uiHandler.removeCallbacks(playbackTicker)
        linePlaybackStopper?.let { uiHandler.removeCallbacks(it) }
        linePlaybackStopper = null
        playerView?.visibility = View.VISIBLE
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(playbackTicker)
        linePlaybackStopper?.let { uiHandler.removeCallbacks(it) }
        linePlaybackStopper = null
        analysisGeneration.incrementAndGet()
        audioAnalysisExecutor.shutdownNow()
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun importSubtitle(uri: Uri) {
        runIo {
            try {
                val imported = store.importSubtitle(uri)
                val loaded = store.load(imported)
                runOnUiThread { openProject(imported, loaded) }
            } catch (error: Exception) {
                showError(error.message ?: "No se pudo importar el archivo")
            }
        }
    }

    private fun openProject(meta: ProjectMeta, loaded: AssDocument? = null) {
        project = meta
        runIo {
            try {
                val doc = loaded ?: store.load(meta)
                val updatedMeta = store.updateStats(meta, doc)
                runOnUiThread {
                    project = updatedMeta
                    document = doc
                    selectedEvent = if (doc.eventCount > 0) 0 else -1
                    eventSearchQuery = ""
                    undoStates.clear()
                    redoStates.clear()
                    dirty = false
                    renderEditor()
                    // Restore the persisted SAF media grant when reopening a project.
                    // If Android revoked the grant, keep the project open and let the user reselect media.
                    updatedMeta.mediaUri?.let { savedUri ->
                        runCatching { startPlayback(Uri.parse(savedUri)) }
                            .onFailure { toast("No se pudo restaurar el multimedia. Vuelve a seleccionarlo.") }
                    }
                }
            } catch (error: Exception) {
                showError(error.message ?: "No se pudo abrir el proyecto")
            }
        }
    }

    private fun renderHub() {
        releasePlayer()
        project = null
        document = null
        val root = page()
        root.addView(horizontal().apply {
            addView(text("AM", 17f, ACCENT, true).apply {
                gravity = Gravity.CENTER
                background = rounded(Color.rgb(31, 43, 69), 13)
                setPadding(dp(12), dp(9), dp(12), dp(9))
            })
            val identity = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            identity.addView(text("AegiMobile Studio", 22f, Color.WHITE, true))
            identity.addView(text("PROFESSIONAL SUBTITLE STUDIO", 9f, MUTED, true))
            addView(identity, weighted())
            addView(button("⚙") { showSettings() })
        })
        root.addView(text("Tu espacio de edición", 14f, MUTED).apply { setPadding(0, dp(10), 0, dp(8)) })

        val recent = store.recentProjects()
        val last = recent.firstOrNull()
        val resume = card().apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(29, 36, 64), Color.rgb(23, 28, 44))
            ).apply { cornerRadius = dp(18).toFloat(); setStroke(dp(1), Color.rgb(77, 103, 174)) }
        }
        resume.addView(text("CONTINUAR PROYECTO", 10f, Color.rgb(145, 170, 255), true))
        if (last == null) {
            resume.addView(text("Tu próximo proyecto empieza aquí", 18f, Color.WHITE, true))
            resume.addView(text("Cuando abras o crees un archivo, aparecerá aquí para que puedas retomarlo rápidamente.", 12f, MUTED))
            resume.addView(button("Crear mi primer proyecto  →") {
                val created = store.createEmpty()
                openProject(created)
            })
        } else {
            resume.addView(text(last.name, 20f, Color.WHITE, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            resume.addView(text(
                "${last.eventCount} eventos   ·   ${last.playResX} × ${last.playResY}   ·   ${if (last.mediaUri != null) "multimedia asociada" else "sin multimedia"}",
                12f, MUTED
            ))
            resume.addView(text("Última apertura · ${last.lastOpened.toDateString()}", 10f, MUTED))
            resume.addView(button("Seguir editando  →") { openProject(last) })
        }
        root.addView(resume)

        root.addView(text("EMPEZAR", 10f, MUTED, true).apply { setPadding(0, dp(8), 0, dp(5)) })
        val actions = horizontal()
        val create = card().apply {
            background = rounded(Color.rgb(38, 31, 69), 16)
            addView(text("＋", 26f, Color.rgb(185, 132, 255), true))
            addView(text("Nuevo .ASS", 16f, Color.WHITE, true))
            addView(text("Proyecto vacío, listo para editar", 11f, MUTED))
            addView(button("Crear proyecto") { openProject(store.createEmpty()) })
            layoutParams = weighted()
        }
        val open = card().apply {
            addView(text("↗", 26f, Color.rgb(111, 202, 224), true))
            addView(text("Abrir archivo", 16f, Color.WHITE, true))
            addView(text("Importa ASS, SSA o SRT", 11f, MUTED))
            addView(button("Seleccionar archivo") { subtitlePicker.launch(arrayOf("*/*")) })
            layoutParams = weighted()
        }
        actions.addView(create)
        actions.addView(open)
        root.addView(actions)

        root.addView(text("HERRAMIENTAS", 10f, MUTED, true).apply { setPadding(0, dp(6), 0, dp(5)) })
        val secondary = horizontal()
        secondary.addView(card().apply {
            addView(text("◷  Recuperación local", 13f, Color.WHITE, true))
            addView(text("Tus proyectos guardados en este dispositivo", 10f, MUTED))
            addView(button("Ver recientes") { pageScroll.smoothScrollTo(0, root.height) })
            layoutParams = weighted()
        })
        secondary.addView(card().apply {
            addView(text("⌘  Automatizaciones", 13f, Color.WHITE, true))
            addView(text("Gestiona tus archivos Lua", 10f, MUTED))
            addView(button("Abrir scripts") { showAutomationManager() })
            layoutParams = weighted()
        })
        root.addView(secondary)

        root.addView(horizontal().apply {
            addView(text("ARCHIVOS RECIENTES", 11f, Color.WHITE, true), weighted())
            addView(text("${recent.size} proyectos", 10f, MUTED))
        })
        if (recent.isEmpty()) {
            root.addView(card().apply {
                addView(text("Aún no hay archivos recientes", 14f, Color.WHITE, true))
                addView(text("Los proyectos que abras se mostrarán aquí con su formato, resolución y número de eventos.", 11f, MUTED))
            })
        } else {
            recent.take(12).forEach { meta ->
                root.addView(card().apply {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { openProject(meta) }
                    setOnLongClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Quitar proyecto")
                            .setMessage("¿Eliminar ${meta.name} del dispositivo?")
                            .setNegativeButton("Cancelar", null)
                            .setPositiveButton("Eliminar") { _, _ -> store.forget(meta); renderHub() }
                            .show()
                        true
                    }
                    addView(horizontal().apply {
                        addView(text(if (meta.name.substringAfterLast('.', "").lowercase() == "srt") "SRT" else "ASS", 12f, ACCENT, true).apply {
                            gravity = Gravity.CENTER
                            background = rounded(Color.rgb(29, 42, 68), 8)
                            setPadding(dp(8), dp(7), dp(8), dp(7))
                        })
                        val labels = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                        labels.addView(text(meta.name, 14f, Color.WHITE, true).apply {
                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                        })
                        labels.addView(text(
                            "${meta.playResX} × ${meta.playResY}  ·  ${meta.eventCount} eventos  ·  ${if (meta.mediaUri != null) "vídeo asociado" else "sin vídeo"}",
                            10f, MUTED
                        ))
                        labels.addView(text(meta.lastOpened.toDateString(), 10f, MUTED))
                        labels.addView(text(meta.localFile, 9f, MUTED).apply {
                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                        addView(labels, weighted())
                        addView(text("›", 22f, MUTED, true))
                    })
                })
            }
        }
        root.addView(card().apply {
            addView(text("ESTADO DEL PROYECTO", 10f, MUTED, true))
            addView(text("Parser ASS y reproductor Media3 integrados. Waveform y espectrograma disponibles en el editor. Automation 4/Lua y la conexión final del proveedor de fuentes libass siguen pendientes.", 11f, MUTED))
        })
        setContentView(pageScroll)
    }

    private fun renderEditor() {
        val meta = project ?: return
        val doc = document ?: return
        val root = page()

        val bar = horizontal()
        bar.addView(button("‹") { confirmBack() })
        bar.addView(text(meta.name, 15f, Color.WHITE, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }, weighted())
        bar.addView(button("Guardar") { saveCurrent() })
        bar.addView(button("Exportar") { showExportOptions() })
        root.addView(bar)
        projectInfoText = text(
            "${doc.playResX} × ${doc.playResY}  ·  ${doc.eventCount} eventos  ·  FPS ${frameDurationMs?.let { String.format(Locale.US, "%.3f", 1000.0 / it) } ?: if (meta.mediaUri != null) "pendiente" else "—"}",
            10f, MUTED
        )
        root.addView(projectInfoText)

        val mediaCard = card()
        mediaCard.addView(text("PREVISUALIZACIÓN MULTIMEDIA", 11f, MUTED, true))
        val videoFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190))
        }
        val video = PlayerView(this).apply {
            useController = true
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            player = this@MainActivity.player
        }
        playerView = video
        videoFrame.addView(video)
        mediaCard.addView(videoFrame)
        mediaCard.addView(horizontal().apply {
            addView(button("Abrir vídeo / audio") { mediaPicker.launch(arrayOf("video/*", "audio/*")) }, weighted())
            addView(button("Buscar por nombre") { mediaFolderPicker.launch(null) }, weighted())
        })
        mediaCard.addView(horizontal().apply {
            addView(button("⏮ Fotograma") { stepVideoFrame(-1) }, weighted())
            addView(button("▶ / ❚❚") { player?.let { if (it.isPlaying) it.pause() else it.play() } }, weighted())
            addView(button("Fotograma ⏭") { stepVideoFrame(1) }, weighted())
        })
        mediaCard.addView(horizontal().apply {
            addView(button("▶ Línea actual") { playSelectedLine(audioOnly = false) }, weighted())
            addView(button("♫ Solo audio de línea") { playSelectedLine(audioOnly = true) }, weighted())
        })
        mediaCard.addView(horizontal().apply {
            addView(button("−5 s") { seekBy(-5000L) }, weighted())
            addView(button("+5 s") { seekBy(5000L) }, weighted())
            addView(button("Velocidad") { showPlaybackSpeed() }, weighted())
        })
        val volume = SeekBar(this).apply {
            max = 100
            progress = ((player?.volume ?: 1f) * 100).toInt()
            contentDescription = "Volumen del reproductor"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) player?.volume = progress / 100f }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        mediaCard.addView(text("VOLUMEN", 10f, MUTED, true))
        mediaCard.addView(volume)
        playbackPositionText = text("00:00 / 00:00", 11f, MUTED, true)
        mediaCard.addView(playbackPositionText)
        val engineStatus = text("ASS: ${doc.playResX.takeIf { it > 0 } ?: 1920} × ${doc.playResY.takeIf { it > 0 } ?: 1080}  ·  libass vía Media3: conectado · build/dispositivo por validar", 11f, MUTED)
        mediaCard.addView(engineStatus)
        root.addView(mediaCard)

        val timelineCard = card()
        timelineCard.addView(text("LÍNEA DE TIEMPO", 11f, MUTED, true))
        val seek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val activePlayer = player ?: return
                    if (fromUser && activePlayer.duration > 0) activePlayer.seekTo(activePlayer.duration * progress / 1000)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) { userSeeking = true }
                override fun onStopTrackingTouch(bar: SeekBar?) { userSeeking = false }
            })
        }
        seekBar = seek
        timelineCard.addView(seek)
        timelineCard.addView(horizontal().apply {
            addView(button("− 1 s") { seekBy(-1000L) }, weighted())
            addView(button("+ 1 s") { seekBy(1000L) }, weighted())
            addView(button("Sync línea") {
                val event = document?.eventAt(selectedEvent)
                if (event != null) player?.seekTo(event.startMs)
            }, weighted())
        })
        root.addView(timelineCard)

        val shortcutCard = card()
        shortcutCard.addView(horizontal().apply {
            addView(text("ATAJOS RÁPIDOS", 10f, MUTED, true), weighted())
            addView(button("Personalizar") { showShortcutManager() })
        })
        val shortcutItems = selectedShortcuts()
        val shortcutStrip = horizontal().apply { gravity = Gravity.CENTER_VERTICAL }
        shortcutItems.forEach { id ->
            val label = shortcutLabel(id) ?: return@forEach
            shortcutStrip.addView(button(label) { runShortcut(id) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(5)
            })
        }
        if (shortcutItems.isEmpty()) shortcutCard.addView(text("No hay atajos visibles. Usa Personalizar para añadir tus herramientas frecuentes.", 11f, MUTED))
        else shortcutCard.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(shortcutStrip) })
        root.addView(shortcutCard)

        val audioCard = card()
        audioCard.addView(text("AUDIO · WAVEFORM / ESPECTROGRAMA", 11f, MUTED, true))
        audioCard.addView(horizontal().apply {
            addView(button("Waveform") { audioAnalysisView?.mode = AudioAnalysisView.Mode.WAVEFORM }, weighted())
            addView(button("Espectrograma") { audioAnalysisView?.mode = AudioAnalysisView.Mode.SPECTROGRAM }, weighted())
            addView(button("Reanalizar") {
                val uri = project?.mediaUri?.let(Uri::parse)
                if (uri == null) toast("Primero asocia un vídeo o audio") else queueAudioAnalysis(uri, force = true)
            }, weighted())
        })
        audioAnalysisView = AudioAnalysisView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(142))
            setResult(audioAnalysisResult)
            onSeek = { position -> player?.seekTo(position) }
        }
        audioCard.addView(audioAnalysisView)
        audioCard.addView(horizontal().apply {
            addView(button("Zoom −") { audioAnalysisView?.zoomBy(1f / 1.5f) }, weighted())
            addView(button("Zoom +") { audioAnalysisView?.zoomBy(1.5f) }, weighted())
            addView(button("Ajustar") { audioAnalysisView?.resetZoom() }, weighted())
        })
        audioCard.addView(text("Análisis PCM por bloques · toca la forma de onda o el espectro para buscar", 10f, MUTED))
        root.addView(audioCard)

        val eventsCard = card()
        eventsCard.addView(text(
            "EVENTOS  ·  ${doc.eventCount} TOTAL  ·  ${doc.dialogueCount} DIÁLOGOS  ·  ${doc.commentCount} COMENTARIOS",
            11f, MUTED, true
        ))
        eventsCard.addView(text(
            "Se conservan los comentarios y todos los tags ASS. Toca una fila para editarla; la búsqueda no altera el índice original.",
            11f, MUTED
        ))
        val search = EditText(this).apply {
            hint = "Buscar texto, tags, actor, estilo o tiempo…"
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            textSize = 13f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            background = rounded(FIELD, 10)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setText(eventSearchQuery)
        }
        eventsCard.addView(search)
        val quick = horizontal()
        quick.addView(button("＋") { checkpoint(); doc.addEvent(); selectedEvent = doc.eventCount - 1; changed(); renderEditor() }, weighted())
        quick.addView(button("Duplicar") {
            if (selectedEvent >= 0) {
                checkpoint()
                if (doc.duplicateEvent(selectedEvent)) { selectedEvent++; changed(); renderEditor() }
            }
        }, weighted())
        quick.addView(button("Comentar") {
            if (selectedEvent >= 0) {
                checkpoint()
                doc.setEvent(selectedEvent) { it.setComment(!it.isComment) }
                changed(); renderEditor()
            }
        }, weighted())
        quick.addView(button("Eliminar") {
            if (selectedEvent >= 0) {
                checkpoint()
                if (doc.removeEvent(selectedEvent)) {
                    selectedEvent = (selectedEvent - 1).coerceAtLeast(0)
                    changed(); renderEditor()
                }
            }
        }, weighted())
        eventsCard.addView(quick)
        val recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            // Keep the list independently scrollable inside the page ScrollView.
            isNestedScrollingEnabled = true
            setHasFixedSize(false)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(440)
            )
        }
        eventAdapter = AssEventAdapter(filteredEventRows(doc, eventSearchQuery)) { index ->
            selectedEvent = index
            populateEventEditor()
            eventAdapter?.selectedIndex = index
        }.also { it.selectedIndex = selectedEvent }
        recycler.adapter = eventAdapter
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                eventSearchQuery = s?.toString().orEmpty()
                eventAdapter?.submit(filteredEventRows(doc, eventSearchQuery))
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        eventsCard.addView(recycler)
        root.addView(eventsCard)
        eventsSectionView = eventsCard

        val editCard = card()
        editCard.addView(text("EDITOR DE EVENTO", 11f, MUTED, true))
        val eventNav = horizontal()
        eventNav.addView(button("‹") { selectEvent(selectedEvent - 1) })
        eventHeaderText = text("LÍNEA ${if (selectedEvent >= 0) selectedEvent + 1 else 0} / ${doc.eventCount}", 11f, Color.WHITE, true)
        eventNav.addView(eventHeaderText, weighted())
        eventNav.addView(button("›") { selectEvent(selectedEvent + 1) })
        eventNav.addView(button("＋") { checkpoint(); doc.addEvent(); selectedEvent = doc.eventCount - 1; changed(); renderEditor() })
        editCard.addView(eventNav)
        val times = horizontal()
        timeStart = EditText(this).apply {
            hint = "Inicio 0:00:00.00"
            setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        timeEnd = EditText(this).apply {
            hint = "Fin 0:00:00.00"
            setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        times.addView(timeStart, weighted())
        times.addView(timeEnd, weighted())
        editCard.addView(times)
        eventMetrics = text("Duración —  ·  CPS —", 10f, MUTED)
        editCard.addView(eventMetrics)
        val styleActorRow = horizontal()
        eventStyle = editorField("Estilo")
        eventActor = editorField("Actor / Personaje")
        styleActorRow.addView(eventStyle, weighted())
        styleActorRow.addView(eventActor, weighted())
        editCard.addView(styleActorRow)
        val layerEffectRow = horizontal()
        eventLayer = editorField("Capa")
        eventEffect = editorField("Efecto")
        eventLayer?.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        layerEffectRow.addView(eventLayer, weighted())
        layerEffectRow.addView(eventEffect, weighted())
        layerEffectRow.visibility = View.GONE
        editCard.addView(button("Más propiedades · Capa y Efecto") {
            layerEffectRow.visibility = if (layerEffectRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        editCard.addView(layerEffectRow)
        eventText = EditText(this).apply {
            hint = "Texto ASS (tags incluidos)"
            setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 14f
            minLines = 3; maxLines = 7; gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(FIELD, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        editCard.addView(eventText)
        editCard.addView(button("Aplicar cambios al evento") { applyEventEdits() })
        editCard.addView(button("Gestor de estilos") { showStyleManager() })
        root.addView(editCard)

        val shiftCard = card()
        shiftCard.addView(text("SHIFT TIMER", 11f, MUTED, true))
        shiftCard.addView(text("Desplaza los eventos del proyecto. Usa milisegundos; el resultado ASS se redondea a centésimas.", 12f, MUTED))
        shiftInput = EditText(this).apply {
            hint = "Desplazamiento en ms (ej. 250 o -500)"
            setTextColor(Color.WHITE); setHintTextColor(MUTED)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            setSingleLine(true)
        }
        shiftCard.addView(shiftInput)
        shiftCard.addView(horizontal().apply {
            addView(button("Aplicar a TODO") {
                val delta = shiftInput?.text?.toString()?.trim()?.toLongOrNull()
                if (delta == null) toast("Introduce milisegundos, por ejemplo 250 o -500") else {
                    checkpoint(); doc.shiftEvents(emptySet(), delta); changed(); renderEditor()
                }
            }, weighted())
            addView(button("Solo evento seleccionado") {
                val delta = shiftInput?.text?.toString()?.trim()?.toLongOrNull()
                if (delta == null) toast("Introduce milisegundos")
                else if (selectedEvent < 0) toast("Selecciona primero un evento")
                else { checkpoint(); doc.shiftEvents(setOf(selectedEvent), delta); changed(); renderEditor() }
            }, weighted())
        })
        shiftCard.addView(text("El resultado ASS se redondea a centésimas; los inicios negativos se limitan a 0. Usa Deshacer para revertir.", 10f, MUTED))
        root.addView(shiftCard)
        shiftSectionView = shiftCard

        val toolsCard = card()
        toolsCard.addView(text("HERRAMIENTAS", 11f, MUTED, true))
        toolsCard.addView(horizontal().apply {
            addView(button("Deshacer") { undo() }, weighted())
            addView(button("Rehacer") { redo() }, weighted())
        })
        toolsCard.addView(horizontal().apply {
            addView(button("Karaoke") { showKaraokeTool() }, weighted())
            addView(button("Posición \\pos / \\move") { showPositionTool() }, weighted())
        })
        toolsCard.addView(horizontal().apply {
            addView(button("Automatizaciones Lua") { showAutomationManager() }, weighted())
            addView(button("Fuentes") { showFontManager() }, weighted())
            addView(button("Estado técnico") { showEngineStatus() }, weighted())
        })
        root.addView(toolsCard)

        val status = text(if (dirty) "Cambios pendientes de guardar" else "Guardado local · ${doc.eventCount} eventos", 11f, MUTED)
        statusText = status
        root.addView(status)

        val editorShell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BACKGROUND)
        }
        editorShell.addView(pageScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val navigation = horizontal().apply {
            background = rounded(PANEL_ELEVATED, 14)
            setPadding(dp(4), dp(5), dp(4), dp(5))
            addView(button("Editor") { pageScroll.smoothScrollTo(0, 0) }, weighted())
            addView(button("Posición") { showPositionTool() }, weighted())
            addView(button("Karaoke") { showKaraokeTool() }, weighted())
            addView(button("Grilla") { pageScroll.post { pageScroll.smoothScrollTo(0, eventsSectionView?.top ?: 0) } }, weighted())
            addView(button("Estilos") { showStyleManager() }, weighted())
        }
        editorShell.addView(navigation, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(10); rightMargin = dp(10); topMargin = dp(4); bottomMargin = dp(5)
        })
        setContentView(editorShell)
        populateEventEditor()
        meta.mediaUri?.let { uriText ->
            runCatching { startPlayback(Uri.parse(uriText)) }
        }
    }

    private fun selectEvent(index: Int) {
        val doc = document ?: return
        if (index !in 0 until doc.eventCount) return
        selectedEvent = index
        populateEventEditor()
        eventAdapter?.selectedIndex = index
    }

    private fun populateEventEditor() {
        val doc = document
        val event = doc?.eventAt(selectedEvent)
        eventHeaderText?.text = if (event == null) "SIN LÍNEA SELECCIONADA" else
            "LÍNEA ${selectedEvent + 1} / ${doc?.eventCount}  ·  ${if (event.isComment) "COMENTARIO" else "DIÁLOGO"}"
        timeStart?.setText(event?.get("Start").orEmpty())
        timeEnd?.setText(event?.get("End").orEmpty())
        eventText?.setText(event?.text.orEmpty())
        eventStyle?.setText(event?.get("Style").orEmpty())
        eventActor?.setText(event?.get("Name").orEmpty())
        eventEffect?.setText(event?.get("Effect").orEmpty())
        eventLayer?.setText(event?.get("Layer", "0").orEmpty())
        if (event == null) {
            eventMetrics?.text = "Selecciona una línea para ver duración y CPS"
        } else {
            val duration = (event.endMs - event.startMs).coerceAtLeast(0L)
            val visible = event.text.replace(Regex("\\{[^}]*}"), "")
                .replace("\\N", " ").replace("\\n", " ").replace("\\h", " ")
            val count = visible.codePointCount(0, visible.length)
            val cps = if (duration > 0L) count * 1000.0 / duration else 0.0
            eventMetrics?.text = "Duración ${duration} ms  ·  $count caracteres  ·  CPS ${String.format(Locale.US, "%.1f", cps)}"
        }
    }

    private fun applyEventEdits() {
        val doc = document ?: return
        val start = timeStart?.text?.toString()?.let { AssTime.parseAss(it) } ?: 0
        val end = timeEnd?.text?.toString()?.let { AssTime.parseAss(it) } ?: 0
        val startText = timeStart?.text?.toString().orEmpty()
        val endText = timeEnd?.text?.toString().orEmpty()
        if (!AssTime.isValidAss(startText) || !AssTime.isValidAss(endText) || end < start) {
            toast("Comprueba los tiempos: el fin debe ser igual o posterior al inicio")
            return
        }
        checkpoint()
        val changed = doc.setEvent(selectedEvent) {
            it.set("Start", AssTime.formatAss(start))
            it.set("End", AssTime.formatAss(end))
            it.set("Text", eventText?.text?.toString().orEmpty())
            it.set("Style", eventStyle?.text?.toString().orEmpty().ifBlank { "Default" })
            it.set("Name", eventActor?.text?.toString().orEmpty())
            it.set("Effect", eventEffect?.text?.toString().orEmpty())
            it.set("Layer", eventLayer?.text?.toString().orEmpty().ifBlank { "0" })
        }
        if (changed) {
            this.dirty = true
            saveCurrent(silent = true)
            renderEditor()
        }
    }

    private fun filteredEventRows(doc: AssDocument, query: String): List<AssEventAdapter.Row> {
        val needle = query.trim()
        return doc.events.mapIndexedNotNull { index, event ->
            val row = AssEventAdapter.Row(index, event)
            if (needle.isBlank()) return@mapIndexedNotNull row
            val searchable = buildString {
                append(index + 1).append(' ')
                append(event.prefix).append(' ')
                append(event.get("Start")).append(' ')
                append(event.get("End")).append(' ')
                append(event.style).append(' ')
                append(event.get("Name")).append(' ')
                append(event.get("Effect")).append(' ')
                append(event.text)
            }
            row.takeIf { searchable.contains(needle, ignoreCase = true) }
        }
    }

    private fun changed() {
        dirty = true
        document?.let { eventAdapter?.submit(filteredEventRows(it, eventSearchQuery)) }
        statusText?.text = "Cambios pendientes de guardar"
        saveCurrent(silent = true)
    }

    private fun checkpoint() {
        val snapshot = document?.serialize() ?: return
        undoStates.addLast(snapshot)
        while (undoStates.size > 50) undoStates.removeFirst()
        redoStates.clear()
    }

    private fun undo() {
        val previous = if (undoStates.isEmpty()) null else undoStates.removeLast()
        if (previous == null) {
            toast("No hay más cambios para deshacer")
            return
        }
        document?.let { redoStates.addLast(it.serialize()) }
        document = AssDocument.parse(previous)
        clampSelectedEvent()
        changed()
        renderEditor()
    }

    private fun redo() {
        val next = if (redoStates.isEmpty()) null else redoStates.removeLast()
        if (next == null) {
            toast("No hay cambios para rehacer")
            return
        }
        document?.let {
            undoStates.addLast(it.serialize())
            while (undoStates.size > 50) undoStates.removeFirst()
        }
        document = AssDocument.parse(next)
        clampSelectedEvent()
        changed()
        renderEditor()
    }

    private fun clampSelectedEvent() {
        val count = document?.eventCount ?: 0
        selectedEvent = if (count == 0) -1 else selectedEvent.coerceIn(0, count - 1)
    }

    private fun saveCurrent(silent: Boolean = false) {
        val meta = project ?: return
        val doc = document ?: return
        runIo {
            try {
                val updated = store.save(meta, doc)
                runOnUiThread {
                    if (project?.id == meta.id) {
                        project = updated
                        dirty = false
                        statusText?.text = "Guardado local · ${doc.eventCount} eventos"
                        if (!silent) toast("Proyecto guardado")
                    }
                }
            } catch (error: Exception) {
                showError(error.message ?: "No se pudo guardar")
            }
        }
    }

    private fun showExportOptions() {
        AlertDialog.Builder(this)
            .setTitle("Exportar proyecto")
            .setItems(arrayOf("Exportar ASS", "Exportar SRT")) { _, which ->
                val name = project?.name?.substringBeforeLast('.', "untitled") ?: "untitled"
                if (which == 0) saveAssPicker.launch("$name.ass") else {
                    AlertDialog.Builder(this)
                        .setTitle("Exportar a SRT")
                        .setMessage("SRT no admite tags ASS, dibujos vectoriales, karaoke ni estilos. Los bloques de override se quitarán del texto exportado. El archivo ASS original del proyecto no se modifica.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Continuar") { _, _ -> saveSrtPicker.launch("$name.srt") }
                        .show()
                }
            }
            .show()
    }

    private fun exportTo(uri: Uri, asSrt: Boolean) {
        val doc = document ?: return
        runIo {
            try {
                store.writeExport(uri, if (asSrt) doc.toSrt() else doc.serialize())
                runOnUiThread { toast(if (asSrt) "SRT exportado" else "ASS exportado") }
            } catch (error: Exception) {
                showError(error.message ?: "No se pudo exportar")
            }
        }
    }

    private fun attachMedia(uri: Uri) {
        val meta = project ?: return
        runCatching { project = store.attachMedia(meta, uri) }
            .onFailure { showError(it.message ?: "No se pudo asociar el archivo") }
        startPlayback(uri)
    }

    private fun startPlayback(uri: Uri) {
        val key = uri.toString()
        if (activeMediaUri == key && player != null) {
            playerView?.player = player
            audioAnalysisView?.setResult(audioAnalysisResult)
            uiHandler.removeCallbacks(playbackTicker); uiHandler.post(playbackTicker)
            return
        }
        releasePlayer()
        activeMediaUri = key
        val instance = ExoPlayer.Builder(this).buildWithAssSupport(
            context = this,
            renderType = AssRenderType.OVERLAY_OPEN_GL,
            config = AssHandlerConfig(maxRenderPixels = 1920 * 1080)
        )
        instance.setSeekParameters(SeekParameters.EXACT)
        player = instance
        playerView?.player = instance
        val mediaBuilder = MediaItem.Builder().setUri(uri)
        val subtitleFile = project?.localFile?.let { java.io.File(it) }
        if (subtitleFile != null && subtitleFile.isFile) {
            val subtitle = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subtitleFile))
                .setMimeType(MimeTypes.TEXT_SSA).setLanguage("und")
                .setLabel("Subtítulos del proyecto ASS").setId("128")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            mediaBuilder.setSubtitleConfigurations(listOf(subtitle))
        }
        instance.setMediaItem(mediaBuilder.build())
        instance.prepare()
        instance.playWhenReady = false
        instance.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) statusText?.text = "Multimedia lista · ASS conectado a libass/Media3"
            }
        })
        playerView?.player = instance
        statusText?.text = "Multimedia asociada · preparando audio y ASS/libass"
        queueAudioAnalysis(uri)
        uiHandler.removeCallbacks(playbackTicker); uiHandler.post(playbackTicker)
    }

    private fun queueAudioAnalysis(uri: Uri, force: Boolean = false) {
        val key = uri.toString()
        if (!force && analyzedMediaUri == key && audioAnalysisResult != null) {
            audioAnalysisView?.setResult(audioAnalysisResult); return
        }
        val generation = analysisGeneration.incrementAndGet()
        analysisTask?.cancel(true)
        analyzedMediaUri = key
        audioAnalysisResult = null
        audioAnalysisView?.setResult(null)
        statusText?.text = "Analizando audio en segundo plano…"
        analysisTask = audioAnalysisExecutor.submit {
            val frameMs = detectVideoFrameDurationMs(this, uri)
            val result = runCatching { AudioAnalyzer.analyze(this, uri) }
            runOnUiThread {
                if (generation != analysisGeneration.get() || isFinishing) return@runOnUiThread
                frameDurationMs = frameMs
                projectInfoText?.text = document?.let { doc ->
                    "${doc.playResX} × ${doc.playResY}  ·  ${doc.eventCount} eventos  ·  FPS ${frameMs?.let { String.format(Locale.US, "%.3f", 1000.0 / it) } ?: "no detectado"}"
                }.orEmpty()
                result.onSuccess { data ->
                    audioAnalysisResult = data
                    audioAnalysisView?.setResult(data)
                    statusText?.text = "Audio analizado · ${data.waveformMin.size} bloques · ${data.sampleRate} Hz"
                }.onFailure { error ->
                    audioAnalysisResult = null; audioAnalysisView?.setResult(null)
                    statusText?.text = "Sin análisis de audio disponible"
                    toast(error.message ?: "No se pudo decodificar la pista de audio")
                }
            }
        }
    }

    private fun stepVideoFrame(direction: Int) {
        val active = player ?: return
        val interval = frameDurationMs
        if (interval == null) { toast("No pude detectar los fotogramas de este vídeo"); return }
        active.seekTo((active.currentPosition + interval * direction).coerceAtLeast(0L))
    }

    private fun playSelectedLine(audioOnly: Boolean) {
        val event = document?.eventAt(selectedEvent)
        val active = player
        if (event == null) { toast("Selecciona una línea primero"); return }
        if (active == null) { toast("Asocia primero un vídeo o audio"); return }
        if (event.endMs <= event.startMs) { toast("La línea tiene una duración no válida"); return }
        linePlaybackStopper?.let { uiHandler.removeCallbacks(it) }
        playerView?.visibility = if (audioOnly) View.INVISIBLE else View.VISIBLE
        active.seekTo(event.startMs)
        active.play()
        val lineEnd = event.endMs
        val stopper = object : Runnable {
            override fun run() {
                val current = player ?: run {
                    playerView?.visibility = View.VISIBLE
                    linePlaybackStopper = null
                    return
                }
                if (!current.isPlaying || current.currentPosition >= lineEnd) {
                    current.pause()
                    playerView?.visibility = View.VISIBLE
                    linePlaybackStopper = null
                } else {
                    uiHandler.postDelayed(this, 20L)
                }
            }
        }
        linePlaybackStopper = stopper
        uiHandler.postDelayed(stopper, 20L)
    }

    private fun seekBy(deltaMs: Long) {
        val active = player ?: return
        active.seekTo((active.currentPosition + deltaMs).coerceAtLeast(0L))
    }

    private fun showPlaybackSpeed() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        AlertDialog.Builder(this).setTitle("Velocidad de reproducción")
            .setItems(speeds.map { "${it}×" }.toTypedArray()) { _, index -> player?.setPlaybackParameters(PlaybackParameters(speeds[index])) }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun formatClock(positionMs: Long): String {
        val value = positionMs.coerceAtLeast(0L)
        val h = value / 3_600_000L; val m = (value / 60_000L) % 60L; val s = (value / 1000L) % 60L
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    private fun releasePlayer() {
        uiHandler.removeCallbacks(playbackTicker)
        linePlaybackStopper?.let { uiHandler.removeCallbacks(it) }
        linePlaybackStopper = null
        playerView?.visibility = View.VISIBLE
        analysisGeneration.incrementAndGet()
        analysisTask?.cancel(true); analysisTask = null
        analyzedMediaUri = null; audioAnalysisResult = null; frameDurationMs = null
        audioAnalysisView?.setResult(null)
        playerView?.player = null
        player?.release(); player = null; playerView = null; activeMediaUri = null
    }

    private fun editorField(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        setTextColor(Color.WHITE)
        setHintTextColor(MUTED)
        textSize = 12f
        setSingleLine(true)
        background = rounded(FIELD, 8)
        setPadding(dp(9), dp(4), dp(9), dp(4))
    }

    private fun shortcutCatalog(): LinkedHashMap<String, String> = linkedMapOf(
        "new" to "＋ Nueva línea",
        "duplicate" to "Duplicar",
        "comment" to "Comentar",
        "delete" to "Eliminar",
        "shift" to "Shift Timer",
        "position" to "Posición",
        "karaoke" to "Karaoke",
        "lua" to "Automatizaciones",
        "fonts" to "Fuentes",
        "styles" to "Estilos",
        "undo" to "Deshacer",
        "redo" to "Rehacer"
    )

    private fun selectedShortcuts(): MutableList<String> {
        val prefs = getSharedPreferences("aegi_shortcuts", MODE_PRIVATE)
        val raw = prefs.getString("items", null)
        return (raw?.split('|') ?: listOf("new", "duplicate", "comment", "shift", "position", "karaoke", "styles"))
            .filter { it in shortcutCatalog().keys }.distinct().toMutableList()
    }

    private fun shortcutLabel(id: String): String? = shortcutCatalog()[id]

    private fun runShortcut(id: String) {
        val doc = document ?: return
        when (id) {
            "new" -> { checkpoint(); doc.addEvent(); selectedEvent = doc.eventCount - 1; changed(); renderEditor() }
            "duplicate" -> if (selectedEvent >= 0) { checkpoint(); if (doc.duplicateEvent(selectedEvent)) { selectedEvent++; changed(); renderEditor() } }
            "comment" -> if (selectedEvent >= 0) { checkpoint(); doc.setEvent(selectedEvent) { it.setComment(!it.isComment) }; changed(); renderEditor() }
            "delete" -> if (selectedEvent >= 0) { checkpoint(); if (doc.removeEvent(selectedEvent)) { selectedEvent = (selectedEvent - 1).coerceAtLeast(0); changed(); renderEditor() } }
            "shift" -> pageScroll.post { pageScroll.smoothScrollTo(0, shiftSectionView?.top ?: 0) }
            "position" -> showPositionTool()
            "karaoke" -> showKaraokeTool()
            "lua" -> showAutomationManager()
            "fonts" -> showFontManager()
            "styles" -> showStyleManager()
            "undo" -> undo()
            "redo" -> redo()
        }
    }

    private fun showShortcutManager() {
        val dialog = Dialog(this)
        val selected = selectedShortcuts()
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(BACKGROUND)
        }
        shell.addView(text("Personalizar atajos", 19f, Color.WHITE, true))
        shell.addView(text("Añade, elimina y cambia el orden de las herramientas que aparecen en la barra rápida del editor.", 11f, MUTED))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun refresh() {
            list.removeAllViews()
            selected.forEachIndexed { index, id ->
                list.addView(horizontal().apply {
                    addView(text(shortcutLabel(id) ?: id, 13f, Color.WHITE, true), weighted())
                    addView(button("↑") {
                        if (index > 0) { val item = selected.removeAt(index); selected.add(index - 1, item); refresh() }
                    })
                    addView(button("↓") {
                        if (index < selected.lastIndex) { val item = selected.removeAt(index); selected.add(index + 1, item); refresh() }
                    })
                    addView(button("×") { selected.removeAt(index); refresh() })
                })
            }
            if (selected.isEmpty()) list.addView(text("Sin atajos seleccionados.", 12f, MUTED))
        }
        refresh()
        val scroll = ScrollView(this).apply { addView(list) }
        shell.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        shell.addView(button("＋ Añadir herramienta") {
            val available = shortcutCatalog().filterKeys { it !in selected }
            if (available.isEmpty()) toast("Ya añadiste todas las herramientas")
            else AlertDialog.Builder(this)
                .setTitle("Añadir atajo")
                .setItems(available.values.toTypedArray()) { _, which ->
                    selected.add(available.keys.elementAt(which)); refresh()
                }.show()
        })
        shell.addView(horizontal().apply {
            addView(button("Cancelar") { dialog.dismiss() }, weighted())
            addView(button("Guardar atajos") {
                getSharedPreferences("aegi_shortcuts", MODE_PRIVATE).edit().putString("items", selected.joinToString("|")).apply()
                dialog.dismiss()
                renderEditor()
                toast("Atajos actualizados")
            }, weighted())
        })
        dialog.setContentView(shell)
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(BACKGROUND))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun showStyleManager() {
        val doc = document ?: return
        val dialog = Dialog(this)
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(BACKGROUND)
        }
        shell.addView(horizontal().apply {
            val titleBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            titleBox.addView(text("Estilos [V4+ Styles]", 19f, Color.WHITE, true))
            titleBox.addView(text("ADMINISTRADOR DE TIPOGRAFÍA Y FORMATO ASS", 9f, MUTED, true))
            addView(titleBox, weighted())
            addView(button("＋ Nuevo") { dialog.dismiss(); showStyleEditor(null) })
        })
        shell.addView(text("Selecciona un estilo para editar sus propiedades. Los cambios se guardan en el documento ASS.", 11f, MUTED).apply {
            setPadding(0, dp(8), 0, dp(10))
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        doc.styles.forEachIndexed { index, style ->
            val styleCard = card().apply {
                addView(horizontal().apply {
                    addView(text("Aa", 20f, ACCENT, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(48), dp(44)))
                    val details = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                    details.addView(text(style.name, 14f, Color.WHITE, true))
                    details.addView(text("${style.fontName}  ·  ${style.fontSize} px  ·  alineación ${style.get("Alignment", "2")}", 10f, MUTED))
                    addView(details, weighted())
                    addView(button("Editar") { dialog.dismiss(); showStyleEditor(index) })
                })
                val preview = text("Subtítulo Aa  ·  ${style.name}", 18f, Color.WHITE, true).apply {
                    typeface = Typeface.create(style.fontName, Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    setTextColor(AssRgba.parse(style.get("PrimaryColour"))?.toAndroidColor() ?: Color.WHITE)
                    background = rounded(Color.rgb(9, 11, 17), 10)
                }
                addView(preview)
                addView(horizontal().apply {
                    addView(button("Duplicar") {
                        checkpoint()
                        if (doc.duplicateStyle(index)) { changed(); dialog.dismiss(); showStyleManager(); toast("Estilo duplicado") }
                    }, weighted())
                    addView(button("Eliminar") {
                        checkpoint()
                        val removed = doc.removeStyle(index)
                        if (!removed) toast("No se puede eliminar Default o un estilo usado por eventos")
                        else { changed(); dialog.dismiss(); showStyleManager(); toast("Estilo eliminado") }
                    }, weighted())
                })
            }
            list.addView(styleCard)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        shell.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        shell.addView(button("Cerrar administrador") { dialog.dismiss() })
        dialog.setContentView(shell)
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(BACKGROUND))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun showStyleEditor(index: Int?) {
        val doc = document ?: return
        val original = index?.let { doc.styleAt(it) }
        val fields = linkedMapOf<String, EditText>()
        val alphaFields = linkedMapOf<String, EditText>()
        val fieldSpecs = listOf(
            "Name" to "Nombre del estilo", "Fontname" to "Familia tipográfica", "Fontsize" to "Tamaño de fuente",
            "Bold" to "Negrita · 0 / 1", "Italic" to "Cursiva · 0 / 1", "Underline" to "Subrayado · 0 / 1", "StrikeOut" to "Tachado · 0 / 1",
            "PrimaryColour" to "Color primario ASS", "SecondaryColour" to "Color secundario ASS",
            "OutlineColour" to "Color de borde ASS", "BackColour" to "Color de sombra / fondo ASS",
            "BorderStyle" to "Tipo de borde", "Outline" to "Grosor de borde", "Shadow" to "Sombra",
            "ScaleX" to "Escala X (%)", "ScaleY" to "Escala Y (%)", "Spacing" to "Espaciado", "Angle" to "Ángulo",
            "Alignment" to "Alineación (1–9)", "MarginL" to "Margen izquierdo", "MarginR" to "Margen derecho",
            "MarginV" to "Margen vertical", "Encoding" to "Encoding"
        )
        val dialog = Dialog(this)
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(BACKGROUND)
        }
        shell.addView(horizontal().apply {
            val titleBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            titleBox.addView(text(if (index == null) "Nuevo estilo ASS" else "Editar estilo ASS", 19f, Color.WHITE, true))
            titleBox.addView(text("PROPIEDADES [V4+ STYLES]", 9f, MUTED, true))
            addView(titleBox, weighted())
            addView(button("Cancelar") { dialog.dismiss() })
        })
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(text("VISTA PREVIA DE TIPOGRAFÍAS", 10f, MUTED, true).apply { setPadding(0, dp(10), 0, dp(5)) })
        val fontNames = listOf("Carrois Gothic SC", "Comic Sans MS", "Courier New", "Lucida Console", "Monotype Corsiva", "Roboto", "Times New Roman", "Arial")
        val fontField = AutoCompleteTextView(this).apply {
            hint = "Familia tipográfica"
            setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 13f
            setSingleLine(true)
            background = rounded(FIELD, 9)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setAdapter(ArrayAdapter(this@MainActivity, android.R.layout.simple_dropdown_item_1line,
                (fontNames + store.installedFonts().map { it.name.substringBeforeLast('.') }).distinct()))
            threshold = 1
            setText(original?.fontName ?: "Arial", false)
        }
        fields["Fontname"] = fontField
        val fontStrip = horizontal().apply { gravity = Gravity.CENTER_VERTICAL }
        fontNames.forEach { family ->
            val sample = TextView(this@MainActivity).apply {
                text = "Subtítulo Aa"
                textSize = 13f
                typeface = Typeface.create(family, Typeface.NORMAL)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = rounded(PANEL_ELEVATED, 9)
                setPadding(dp(11), dp(6), dp(11), dp(6))
                setOnClickListener { fontField.setText(family); fontField.typeface = Typeface.create(family, Typeface.NORMAL) }
            }
            fontStrip.addView(sample, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)).apply { marginEnd = dp(6) })
        }
        val fontScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(fontStrip) }
        content.addView(fontScroll)
        content.addView(fontField)

        fun addSection(title: String) {
            content.addView(text(title, 10f, Color.rgb(137, 164, 232), true).apply { setPadding(0, dp(14), 0, dp(6)) })
        }
        fun defaultFor(key: String): String = when (key) {
            "Name" -> "Nuevo estilo"; "Fontname" -> "Arial"; "Fontsize" -> "65"
            "Bold", "Italic", "Underline", "StrikeOut" -> "0"
            "PrimaryColour" -> "&H00FF0000&"; "SecondaryColour" -> "&H00FFFFFF&"
            "OutlineColour" -> "&H00201060&"; "BackColour" -> "&H00201060&"
            "BorderStyle" -> "1"; "Outline" -> "3"; "Shadow" -> "2"
            "ScaleX", "ScaleY" -> "100"; "Spacing", "Angle" -> "0"; "Alignment" -> "2"
            "MarginL", "MarginR", "MarginV" -> "10"; "Encoding" -> "1"
            else -> ""
        }
        val colorKeys = setOf("PrimaryColour", "SecondaryColour", "OutlineColour", "BackColour")
        fieldSpecs.forEach { (key, hintText) ->
            if (key == "Name") addSection("IDENTIDAD")
            if (key == "PrimaryColour") addSection("COLORES ASS · CÓDIGO &HAABBGGRR&")
            if (key == "BorderStyle") addSection("BORDE Y SOMBRA")
            if (key == "ScaleX") addSection("TRANSFORMACIÓN Y ESPACIADO")
            if (key == "Alignment") addSection("ALINEACIÓN · NINE-POSITION")
            if (key == "MarginL") addSection("MÁRGENES Y CODIFICACIÓN")
            if (key == "Fontname") return@forEach
            if (key in setOf("Bold", "Italic", "Underline", "StrikeOut")) {
                val input = editorField(hintText).apply {
                    setText(original?.get(key).orEmpty().ifBlank { "0" })
                    visibility = View.GONE
                }
                fields[key] = input
                val label = when (key) { "Bold" -> "Negrita"; "Italic" -> "Cursiva"; "Underline" -> "Subrayado"; else -> "Tachado" }
                val toggleRow = horizontal()
                toggleRow.addView(text(label, 12f, Color.WHITE, true), weighted())
                lateinit var off: Button
                lateinit var on: Button
                off = button("OFF") { input.setText("0"); off.background = rounded(Color.rgb(48, 83, 126), 9); on.background = rounded(PANEL_ELEVATED, 9) }
                on = button("ON") { input.setText("1"); on.background = rounded(Color.rgb(48, 83, 126), 9); off.background = rounded(PANEL_ELEVATED, 9) }
                if (input.text.toString() == "1") on.background = rounded(Color.rgb(48, 83, 126), 9)
                else off.background = rounded(Color.rgb(48, 83, 126), 9)
                toggleRow.addView(off)
                toggleRow.addView(on)
                toggleRow.addView(input)
                content.addView(toggleRow)
                return@forEach
            }
            val input = editorField(hintText).apply {
                setText(original?.get(key).orEmpty().ifBlank { defaultFor(key) })
                inputType = if (key == "Name" || key == "Fontname" || colorKeys.contains(key)) InputType.TYPE_CLASS_TEXT
                    else InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
            fields[key] = input
            val line = horizontal()
            line.addView(input, weighted())
            if (colorKeys.contains(key)) line.addView(button("Color") { showAssColorPicker(input) })
            content.addView(line)
            if (colorKeys.contains(key)) {
                val alphaLabel = when (key) {
                    "PrimaryColour" -> "Opacidad primario (0–255)"; "SecondaryColour" -> "Opacidad secundario (0–255)"
                    "OutlineColour" -> "Opacidad borde (0–255)"; else -> "Opacidad sombra (0–255)"
                }
                val opacity = AssRgba.parse(input.text.toString())?.alpha ?: 255
                val alphaInput = editorField(alphaLabel).apply {
                    setText(opacity.toString())
                    inputType = InputType.TYPE_CLASS_NUMBER
                }
                alphaFields[key] = alphaInput
                content.addView(alphaInput)
            }
        }
        val alignmentInput = fields["Alignment"]!!
        val alignmentGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val alignmentButtons = linkedMapOf<Int, Button>()
        fun refreshAlignmentButtons() {
            val selected = alignmentInput.text.toString().toIntOrNull() ?: 2
            alignmentButtons.forEach { (value, chip) ->
                chip.background = rounded(if (value == selected) Color.rgb(57, 82, 139) else PANEL_ELEVATED, 9)
            }
        }
        listOf(listOf(7, 8, 9), listOf(4, 5, 6), listOf(1, 2, 3)).forEach { rowValues ->
            alignmentGrid.addView(horizontal().apply {
                rowValues.forEach { value ->
                    val chip = button(value.toString()) { alignmentInput.setText(value.toString()); refreshAlignmentButtons() }
                    alignmentButtons[value] = chip
                    addView(chip, weighted())
                }
            })
        }
        refreshAlignmentButtons()
        content.addView(alignmentGrid)
        content.addView(text("El valor se escribe en Alignment y corresponde a la etiqueta ASS \\an1–\\an9.", 10f, MUTED))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        shell.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        shell.addView(button("Guardar estilo") {
            val name = fields["Name"]?.text?.toString()?.trim().orEmpty().ifBlank { "Nuevo estilo" }
            alphaFields.forEach { (key, alphaInput) ->
                val colorField = fields[key] ?: return@forEach
                val parsed = AssRgba.parse(colorField.text.toString())
                val alpha = alphaInput.text.toString().toIntOrNull()?.coerceIn(0, 255)
                if (parsed != null && alpha != null) colorField.setText(parsed.copy(alpha = alpha).toAss())
            }
            if (index == null) {
                checkpoint()
                if (!doc.addStyle(name)) { toast("Ya existe un estilo con ese nombre"); return@button }
                val createdIndex = doc.styles.indexOfFirst { it.name.equals(name, true) }
                if (createdIndex >= 0) applyStyleFields(doc, createdIndex, fields)
            } else {
                checkpoint()
                applyStyleFields(doc, index, fields)
            }
            changed()
            dialog.dismiss()
            renderEditor()
        })
        dialog.setContentView(shell)
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(BACKGROUND))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun applyStyleFields(doc: AssDocument, index: Int, inputs: Map<String, EditText>) {
        doc.setStyle(index) { style ->
            inputs.forEach { (key, value) ->
                val textValue = value.text?.toString()?.trim().orEmpty()
                if (textValue.isNotEmpty()) style.set(key, textValue)
            }
        }
    }

    private fun showAssColorPicker(target: EditText) {
        val fallback = AssRgba(0, 100, 255, 255)
        val initial = AssRgba.parse(target.text?.toString().orEmpty()) ?: fallback
        val hsv = FloatArray(3)
        Color.RGBToHSV(initial.red, initial.green, initial.blue, hsv)
        var alpha = initial.alpha
        val controls = linkedMapOf<String, SeekBar>()
        val preview = TextView(this).apply {
            text = "Vista previa"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(12), dp(10), dp(12))
        }
        val codeField = editorField("Código ASS · &HAABBGGRR&").apply {
            setText(initial.toAss())
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        fun currentAss(): String {
            val color = Color.HSVToColor(alpha, hsv)
            return AssRgba(Color.red(color), Color.green(color), Color.blue(color), alpha).toAss()
        }
        fun updatePreview() {
            val color = Color.HSVToColor(alpha, hsv)
            preview.setBackgroundColor(color)
            preview.text = currentAss()
            codeField.setText(currentAss())
        }
        fun applyAss(value: String) {
            val parsed = AssRgba.parse(value)
            if (parsed == null) {
                toast("Código inválido. Usa formato ASS &HAABBGGRR&")
                return
            }
            Color.RGBToHSV(parsed.red, parsed.green, parsed.blue, hsv)
            alpha = parsed.alpha
            controls["Matiz"]?.progress = hsv[0].toInt()
            controls["Saturación"]?.progress = (hsv[1] * 100).toInt()
            controls["Valor"]?.progress = (hsv[2] * 100).toInt()
            controls["Opacidad"]?.progress = alpha * 100 / 255
            updatePreview()
        }
        fun slider(label: String, max: Int, start: Int, changedValue: (Int) -> Unit) {
            layout.addView(text(label, 12f, MUTED, true))
            val seek = SeekBar(this).apply {
                this.max = max
                progress = start
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { changedValue(progress); updatePreview() }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }
            controls[label] = seek
            layout.addView(seek)
        }
        layout.addView(text("CÓDIGO DE COLOR", 10f, Color.rgb(137, 164, 232), true))
        layout.addView(codeField)
        layout.addView(horizontal().apply {
            addView(button("Pegar") {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty()
                if (pasted.isNotBlank()) applyAss(pasted.trim()) else toast("El portapapeles está vacío")
            }, weighted())
            addView(button("Usar código") { applyAss(codeField.text.toString().trim()) }, weighted())
        })
        slider("Matiz", 360, hsv[0].toInt()) { hsv[0] = it.toFloat() }
        slider("Saturación", 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f }
        slider("Valor", 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f }
        slider("Opacidad", 100, alpha * 100 / 255) { alpha = it * 255 / 100 }
        layout.addView(text("VISTA PREVIA", 10f, Color.rgb(137, 164, 232), true))
        layout.addView(preview)
        val recentCodes = (getSharedPreferences("aegi_colors", MODE_PRIVATE).getString("recent", "") ?: "")
            .split('|').filter { it.isNotBlank() }.take(10)
        if (recentCodes.isNotEmpty()) {
            layout.addView(text("ÚLTIMOS COLORES", 10f, Color.rgb(137, 164, 232), true))
            val chips = horizontal()
            recentCodes.forEach { code ->
                val color = AssRgba.parse(code)
                chips.addView(button("■") {
                    applyAss(code)
                }.apply {
                    if (color != null) background = rounded(color.toAndroidColor(), 7)
                    contentDescription = "Usar color $code"
                })
            }
            layout.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        }
        updatePreview()
        AlertDialog.Builder(this)
            .setTitle("Selector de color ASS · HSV / alpha")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Copiar") { _, _ ->
                val ass = currentAss()
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ASS color", ass))
                toast("Código copiado: $ass")
            }
            .setPositiveButton("Aplicar") { _, _ ->
                val ass = currentAss()
                target.setText(ass)
                val prefs = getSharedPreferences("aegi_colors", MODE_PRIVATE)
                val old = (prefs.getString("recent", "") ?: "").split('|').filter { it.isNotBlank() }
                prefs.edit().putString("recent", (listOf(ass) + old.filterNot { it == ass }).take(10).joinToString("|")).apply()
            }.show()
    }

    private fun showKaraokeTool() {
        val event = document?.eventAt(selectedEvent) ?: return
        val input = EditText(this).apply {
            setText(event.text)
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            minLines = 4
            gravity = Gravity.TOP
            background = rounded(FIELD, 10)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val total = ((event.endMs - event.startMs).coerceAtLeast(0)).toString()
        val durationInfo = text("Duración de línea: $total ms. La división automática reparte centésimas según la longitud de cada palabra.", 12f, MUTED)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
            addView(durationInfo)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Editor karaoke ASS")
            .setView(content)
            .setNeutralButton("Analizar sílabas") { _, _ ->
                val syllables = KaraokeTools.parse(input.text.toString())
                val report = if (syllables.isEmpty()) "No se encontraron tags \\k, \\K, \\kf o \\ko." else
                    syllables.mapIndexed { i, item -> "${i + 1}. ${item.tag}${item.durationCentiseconds} · ${item.text}" }.joinToString("\n")
                AlertDialog.Builder(this).setTitle("Sílabas detectadas: ${syllables.size}").setMessage(report).setPositiveButton("Cerrar", null).show()
            }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Auto dividir palabras") { _, _ ->
                checkpoint()
                val result = KaraokeTools.createFromPlainText(input.text.toString(), event.endMs - event.startMs, "k")
                document?.setEvent(selectedEvent) { it.set("Text", result) }
                changed()
                renderEditor()
            }
            .show()
    }

    private fun showPositionTool() {
        val currentText = eventText?.text?.toString() ?: document?.eventAt(selectedEvent)?.text ?: return
        val x = editorField("X inicial").apply { setText((document?.playResX?.div(2) ?: 960).toString()) }
        val y = editorField("Y inicial").apply { setText((document?.playResY?.minus(80) ?: 1000).toString()) }
        val x2 = editorField("X final").apply { setText(x.text) }
        val y2 = editorField("Y final").apply { setText(y.text) }
        val start = editorField("Inicio move (ms)").apply { setText("0") }
        val end = editorField("Fin move (ms)").apply { setText((document?.eventAt(selectedEvent)?.let { it.endMs - it.startMs } ?: 1000).toString()) }
        val fields = listOf(x, y, x2, y2, start, end)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        layout.addView(text("Coordenadas en PlayRes del proyecto. Las flechas ajustan la posición en pasos de 10 píxeles.", 12f, MUTED))
        val xy = horizontal().apply { addView(x, weighted()); addView(y, weighted()) }
        layout.addView(xy)
        layout.addView(text("JOYSTICK · ajuste en pasos de 10 unidades", 10f, MUTED, true))
        fun movePad(dx: Int, dy: Int) {
            x.setText(((x.text.toString().toIntOrNull() ?: 0) + dx * 10).coerceIn(0, document?.playResX ?: 3840).toString())
            y.setText(((y.text.toString().toIntOrNull() ?: 0) + dy * 10).coerceIn(0, document?.playResY ?: 2160).toString())
        }
        val pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listOf(
            listOf("↖" to (-1 to -1), "↑" to (0 to -1), "↗" to (1 to -1)),
            listOf("←" to (-1 to 0), "◎" to (0 to 0), "→" to (1 to 0)),
            listOf("↙" to (-1 to 1), "↓" to (0 to 1), "↘" to (1 to 1))
        ).forEach { rowItems ->
            pad.addView(horizontal().apply {
                rowItems.forEach { (label, vector) ->
                    addView(button(label) {
                        if (vector.first == 0 && vector.second == 0) {
                            x.setText((document?.playResX?.div(2) ?: 960).toString())
                            y.setText((document?.playResY?.div(2) ?: 540).toString())
                        } else movePad(vector.first, vector.second)
                    }, weighted())
                }
            })
        }
        layout.addView(pad)
        layout.addView(horizontal().apply { addView(x2, weighted()); addView(y2, weighted()) })
        layout.addView(horizontal().apply { addView(start, weighted()); addView(end, weighted()) })
        AlertDialog.Builder(this)
            .setTitle("Posicionamiento ASS")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Aplicar \\move") { _, _ ->
                val values = fields.map { it.text.toString().toIntOrNull() }
                if (values.any { it == null }) { toast("Completa todas las coordenadas y tiempos"); return@setNeutralButton }
                val updated = AssPositionTools.setMove(currentText, values[0]!!, values[1]!!, values[2]!!, values[3]!!, values[4]!!.toLong(), values[5]!!.toLong())
                eventText?.setText(updated)
                toast("\\move insertado. Pulsa Aplicar cambios al evento para guardarlo.")
            }
            .setPositiveButton("Aplicar \\pos") { _, _ ->
                val px = x.text.toString().toIntOrNull()
                val py = y.text.toString().toIntOrNull()
                if (px == null || py == null) { toast("Introduce coordenadas válidas"); return@setPositiveButton }
                eventText?.setText(AssPositionTools.setPosition(currentText, px, py))
                toast("\\pos insertado. Pulsa Aplicar cambios al evento para guardarlo.")
            }
            .show()
    }

    private fun showFontManager() {
        val fonts = store.installedFonts()
        val labels = listOf("＋ Importar fuente TTF / OTF") + fonts.map { it.name }
        AlertDialog.Builder(this).setTitle("Fuentes guardadas · ${fonts.size}")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*"))
                else {
                    val selected = fonts[which - 1]
                    AlertDialog.Builder(this).setMessage("${selected.name}\n${selected.length() / 1024} KB\n\nGuardada en el almacenamiento privado. La integración con el proveedor nativo de libass aún está pendiente.")
                        .setNegativeButton("Cerrar", null)
                        .setPositiveButton("Eliminar") { _, _ -> store.removeFont(selected.name); toast("Fuente eliminada") }
                        .show()
                }
            }.setNegativeButton("Cerrar", null).show()
    }

    private fun importFont(uri: Uri) {
        runIo {
            try {
                val name = store.saveImportedFont(uri)
                runOnUiThread { toast("$name guardada. Añade la familia a tu estilo ASS si corresponde."); showFontManager() }
            } catch (error: Exception) { showError(error.message ?: "No se pudo importar la fuente") }
        }
    }

    private fun showAutomationManager() {
        val scripts = store.installedScripts()
        val labels = arrayOf("Importar script Lua...", "Ver scripts instalados (${scripts.size})")
        AlertDialog.Builder(this)
            .setTitle("Automatizaciones")
            .setItems(labels) { _, which ->
                if (which == 0) luaPicker.launch(arrayOf("*/*"))
                else showScriptList(scripts)
            }
            .setMessage("Los scripts se pueden importar y gestionar. El runtime y la API Automation 4 de Aegisub todavía no están conectados.")
            .show()
    }

    private fun showScriptList(scripts: List<String>) {
        if (scripts.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Scripts instalados").setMessage("No hay scripts Lua instalados.").setPositiveButton("Cerrar", null).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Scripts instalados (no ejecutables aún)")
            .setItems(scripts.toTypedArray()) { _, index ->
                AlertDialog.Builder(this)
                    .setMessage("${scripts[index]}\n\nEl archivo está instalado. El host Automation 4 y la API de Aegisub todavía no están conectados.")
                    .setNegativeButton("Cerrar", null)
                    .setPositiveButton("Eliminar") { _, _ ->
                        store.removeScript(scripts[index])
                        toast("Script eliminado")
                    }.show()
            }.show()
    }

    private fun importLua(uri: Uri) {
        runIo {
            try {
                val name = store.saveImportedLua(uri)
                runOnUiThread { toast("$name instalado. No se ejecutó.") }
            } catch (error: Exception) {
                showError(error.message ?: "No se pudo instalar el script")
            }
        }
    }

    private fun showEngineStatus() {
        val native = runCatching { NativeBridge.nativeBuildStatus() }.getOrElse { "No se pudo cargar la biblioteca JNI: ${it.message}" }
        val summary = runCatching { NativeBridge.nativeSummarizeAss(document?.serialize().orEmpty()) }.getOrElse { "Resumen nativo no disponible" }
        AlertDialog.Builder(this)
            .setTitle("Estado de implementación")
            .setMessage("$native\n\nResumen ASS nativo: $summary\n\nRenderizado ASS: libass Media3 conectado; validación visual en dispositivo pendiente.\nAudio: decodificación PCM, waveform y espectrograma integrados en código; probar códecs y archivos largos.\nAutomation 4: los .lua se almacenan, pero todavía no se ejecutan macros.\nFuentes: importación TTF/OTF a almacenamiento privado; falta conectarlas al proveedor de fuentes nativo de libass.\nShift Timer: desfase total o del evento seleccionado en ms, con undo.\nKaraoke: generación y análisis básico de sílabas disponible.\nPosición: inserción de \\pos y \\move disponible.")
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun showSettings() {
        val prefs = getSharedPreferences("aegi_settings", MODE_PRIVATE)
        val lang = prefs.getString("language", "Español") ?: "Español"
        val theme = prefs.getString("palette", "Midnight Blue") ?: "Midnight Blue"
        AlertDialog.Builder(this)
            .setTitle("Configuración")
            .setMessage("Idioma guardado: $lang\nPaleta: $theme\nResolución base: 1920 × 1080\n\nIdioma y paleta se guardan como preferencias, pero la traducción completa, el cambio visual de las ocho paletas y la configuración de PlayRes aún están pendientes.")
            .setNegativeButton("Paleta") { _, _ ->
                val palettes = arrayOf("Midnight Blue", "Graphite", "Obsidian", "Aubergine", "Ocean", "Emerald", "Crimson", "Light Studio")
                AlertDialog.Builder(this).setTitle("Paleta preferida").setItems(palettes) { _, index ->
                    prefs.edit().putString("palette", palettes[index]).apply()
                    toast("Preferencia guardada. La aplicación visual del tema está pendiente.")
                }.show()
            }
            .setNeutralButton("Idioma") { _, _ ->
                AlertDialog.Builder(this).setTitle("Idioma").setItems(arrayOf("Español", "Português", "English")) { _, index ->
                    val values = arrayOf("Español", "Português", "English")
                    prefs.edit().putString("language", values[index]).apply()
                    toast("Preferencia guardada. Las traducciones están pendientes.")
                }.show()
            }
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun confirmBack() {
        if (!dirty) {
            renderHub()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Cambios pendientes")
            .setMessage("¿Guardar los cambios antes de volver al Project Hub?")
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Volver sin guardar") { _, _ -> renderHub() }
            .setPositiveButton("Guardar") { _, _ -> saveCurrent(); renderHub() }
            .show()
    }

    @Deprecated("Use the toolbar back action")
    override fun onBackPressed() {
        if (project != null) confirmBack() else super.onBackPressed()
    }

    private fun runIo(action: () -> Unit) {
        Thread(action, "AegiMobile-IO").apply { isDaemon = true; start() }
    }

    private fun showError(message: String) {
        runOnUiThread { AlertDialog.Builder(this).setTitle("Error").setMessage(message).setPositiveButton("Aceptar", null).show() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private lateinit var pageScroll: ScrollView

    private fun page(): LinearLayout {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(20))
        }
        pageScroll = ScrollView(this).apply {
            setBackgroundColor(BACKGROUND)
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return content
    }

    private fun header(title: String, subtitle: String, showLogo: Boolean): View = card().apply {
        if (showLogo) addView(text("A M", 12f, Color.rgb(139, 172, 255), true))
        addView(text(title, 23f, Color.WHITE, true))
        addView(text(subtitle, 10f, MUTED, true))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(13), dp(12), dp(13), dp(12))
        background = rounded(PANEL, 14)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        }
    }

    private fun horizontal(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = rounded(Color.rgb(42, 58, 91), 10)
        setOnClickListener { action() }
        minimumHeight = dp(42)
        setPadding(dp(8), 0, dp(8), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(5)
            bottomMargin = dp(4)
            topMargin = dp(4)
        }
    }

    private fun weighted(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginEnd = dp(4)
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun Long.toDateString(): String = java.text.DateFormat.getDateTimeInstance(
        java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, Locale.getDefault()
    ).format(java.util.Date(this))

    companion object {
        private val BACKGROUND = Color.rgb(9, 11, 17)
        private val PANEL = Color.rgb(25, 29, 43)
        private val PANEL_ELEVATED = Color.rgb(32, 37, 56)
        private val FIELD = Color.rgb(8, 10, 16)
        private val ACCENT = Color.rgb(109, 140, 255)
        private val TURQUOISE = Color.rgb(35, 201, 217)
        private val MUTED = Color.rgb(146, 155, 173)
    }
}
