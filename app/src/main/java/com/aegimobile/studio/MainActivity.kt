package com.aegimobile.studio

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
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
    private var eventStyle: EditText? = null
    private var eventActor: EditText? = null
    private var eventEffect: EditText? = null
    private var eventLayer: EditText? = null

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
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(playbackTicker)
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
        root.addView(header("AegiMobile Studio", "PROFESSIONAL SUBTITLE EDITOR", true))

        val hero = card()
        hero.addView(text("Tu espacio de subtitulación", 21f, Color.WHITE, true))
        hero.addView(text("Editor Android nativo · proyectos ASS/SSA/SRT · reproducción multimedia", 13f, MUTED))
        val primaryRow = horizontal()
        primaryRow.addView(button("＋  Proyecto vacío") {
            val created = store.createEmpty()
            openProject(created)
        }, weighted())
        primaryRow.addView(button("Abrir ASS / SRT") { subtitlePicker.launch(arrayOf("*/*")) }, weighted())
        hero.addView(primaryRow)
        root.addView(hero)

        val section = horizontal()
        section.addView(text("Proyectos recientes", 17f, Color.WHITE, true), weighted())
        section.addView(button("⚙") { showSettings() })
        root.addView(section)

        val recent = store.recentProjects()
        if (recent.isEmpty()) {
            val empty = card()
            empty.addView(text("Todavía no hay proyectos", 15f, Color.WHITE, true))
            empty.addView(text("Crea un proyecto o importa un archivo de subtítulos para comenzar.", 13f, MUTED))
            root.addView(empty)
        } else {
            recent.forEach { meta ->
                val item = card().apply {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { openProject(meta) }
                    setOnLongClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Eliminar proyecto")
                            .setMessage("¿Eliminar ${meta.name} del dispositivo?")
                            .setNegativeButton("Cancelar", null)
                            .setPositiveButton("Eliminar") { _, _ ->
                                store.forget(meta)
                                renderHub()
                            }.show()
                        true
                    }
                }
                item.addView(text(meta.name, 15f, Color.WHITE, true))
                item.addView(text(
                    "${if (meta.name.substringAfterLast('.', "").lowercase() == "srt") "SRT importado" else "ASS/SSA"}  ·  ${meta.playResX}×${meta.playResY}  ·  ${meta.eventCount} eventos  ·  ${if (meta.mediaUri != null) "multimedia asociada" else "sin multimedia"}",
                    12f, MUTED
                ))
                item.addView(text("Última apertura: ${meta.lastOpened.toDateString()}", 11f, MUTED))
                root.addView(item)
            }
        }

        val footer = card()
        footer.addView(text("Estado del motor", 13f, Color.WHITE, true))
        footer.addView(text("Parser ASS y reproductor con libass Media3. Automatización Automation 4 todavía en desarrollo.", 12f, MUTED))
        root.addView(footer)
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
            addView(button("⏮ 1 fotograma") { stepVideoFrame(-1) }, weighted())
            addView(button("▶ / ❚❚") { player?.let { if (it.isPlaying) it.pause() else it.play() } }, weighted())
            addView(button("1 fotograma ⏭") { stepVideoFrame(1) }, weighted())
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
            background = rounded(Color.rgb(18, 22, 30), 10)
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

        val editCard = card()
        editCard.addView(text("EDITOR DE EVENTO", 11f, MUTED, true))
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
        editCard.addView(layerEffectRow)
        eventText = EditText(this).apply {
            hint = "Texto ASS (tags incluidos)"
            setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 14f
            minLines = 3; maxLines = 7; gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = rounded(Color.rgb(18, 22, 30), 10)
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

        setContentView(pageScroll)
        populateEventEditor()
        meta.mediaUri?.let { uriText ->
            runCatching { startPlayback(Uri.parse(uriText)) }
        }
    }

    private fun populateEventEditor() {
        val event = document?.eventAt(selectedEvent)
        timeStart?.setText(event?.get("Start").orEmpty())
        timeEnd?.setText(event?.get("End").orEmpty())
        eventText?.setText(event?.text.orEmpty())
        eventStyle?.setText(event?.get("Style").orEmpty())
        eventActor?.setText(event?.get("Name").orEmpty())
        eventEffect?.setText(event?.get("Effect").orEmpty())
        eventLayer?.setText(event?.get("Layer", "0").orEmpty())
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
        background = rounded(Color.rgb(18, 22, 30), 8)
        setPadding(dp(9), dp(4), dp(9), dp(4))
    }

    private fun showStyleManager() {
        val doc = document ?: return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        doc.styles.forEachIndexed { index, style ->
            val row = horizontal()
            row.addView(text("${style.name} · ${style.fontName} ${style.fontSize}", 13f, Color.WHITE, true), weighted())
            row.addView(button("Editar") { showStyleEditor(index) })
            row.addView(button("⧉") {
                checkpoint()
                if (doc.duplicateStyle(index)) { changed(); toast("Estilo duplicado") }
                showStyleManager()
            })
            row.addView(button("×") {
                checkpoint()
                val removed = doc.removeStyle(index)
                if (!removed) toast("No se puede eliminar Default o un estilo usado por eventos")
                else { changed(); toast("Estilo eliminado") }
                showStyleManager()
            })
            container.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(container) }
        AlertDialog.Builder(this)
            .setTitle("Gestor de estilos ASS")
            .setView(scroll)
            .setNegativeButton("Cerrar", null)
            .setPositiveButton("＋ Nuevo estilo") { _, _ -> showStyleEditor(null) }
            .show()
    }

    private fun showStyleEditor(index: Int?) {
        val doc = document ?: return
        val original = index?.let { doc.styleAt(it) }
        val fields = linkedMapOf<String, EditText>()
        val fieldSpecs = listOf(
            "Name" to "Nombre", "Fontname" to "Fuente", "Fontsize" to "Tamaño",
            "PrimaryColour" to "Color primario ASS", "SecondaryColour" to "Color secundario ASS",
            "OutlineColour" to "Color de borde ASS", "BorderStyle" to "Tipo de borde",
            "Outline" to "Grosor de borde", "Shadow" to "Sombra", "Alignment" to "Alineación (1-9)",
            "MarginL" to "Margen izquierdo", "MarginR" to "Margen derecho", "MarginV" to "Margen vertical"
        )
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        fieldSpecs.forEach { (key, hintText) ->
            val input: EditText = if (key == "Fontname") {
                AutoCompleteTextView(this).apply {
                    hint = hintText
                    setTextColor(Color.WHITE); setHintTextColor(MUTED); textSize = 12f; setSingleLine(true)
                    background = rounded(Color.rgb(18, 22, 30), 8)
                    setPadding(dp(9), dp(4), dp(9), dp(4))
                    val names = listOf("Carrois Gothic SC", "Comic Sans MS", "Courier New", "Lucida Console", "Monotype Corsiva", "Roboto", "Times New Roman", "Arial")
                    val choices = (names + store.installedFonts().map { it.name.substringBeforeLast('.') }).distinct()
                    setAdapter(ArrayAdapter(this@MainActivity, android.R.layout.simple_dropdown_item_1line, choices))
                    threshold = 1
                }
            } else editorField(hintText)
            input.setText(original?.get(key).orEmpty().ifBlank {
                when (key) {
                    "Name" -> "Nuevo estilo"
                    "Fontname" -> "Arial"
                    "Fontsize" -> "65"
                    "PrimaryColour" -> "&H00FF0000"
                    "SecondaryColour" -> "&H00FFFFFF"
                    "OutlineColour" -> "&H00602010"
                    "BorderStyle" -> "1"
                    "Outline" -> "3"
                    "Shadow" -> "2"
                    "Alignment" -> "2"
                    "MarginL", "MarginR", "MarginV" -> "10"
                    else -> ""
                }
            })
            fields[key] = input
            val line = horizontal()
            line.addView(input, weighted())
            if (key.endsWith("Colour")) line.addView(button("HSV") { showAssColorPicker(input) })
            layout.addView(line)
        }
        AlertDialog.Builder(this)
            .setTitle(if (index == null) "Crear estilo" else "Editar estilo")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val name = fields["Name"]?.text?.toString()?.trim().orEmpty().ifBlank { "Nuevo estilo" }
                if (index == null) {
                    checkpoint()
                    if (!doc.addStyle(name)) { toast("Ya existe un estilo con ese nombre"); return@setPositiveButton }
                    val createdIndex = doc.styles.indexOfFirst { it.name.equals(name, true) }
                    if (createdIndex >= 0) applyStyleFields(doc, createdIndex, fields)
                } else {
                    checkpoint()
                    applyStyleFields(doc, index, fields)
                }
                changed()
                renderEditor()
            }.show()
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
        val preview = TextView(this).apply {
            text = "Vista previa del color"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(12), dp(10), dp(12))
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        fun updatePreview() {
            preview.setBackgroundColor(Color.HSVToColor(alpha, hsv))
            preview.text = "${AssRgba(Color.red(Color.HSVToColor(alpha, hsv)), Color.green(Color.HSVToColor(alpha, hsv)), Color.blue(Color.HSVToColor(alpha, hsv)), alpha).toAss()}"
        }
        fun slider(label: String, max: Int, start: Int, changedValue: (Int) -> Unit) {
            layout.addView(text(label, 12f, MUTED, true))
            val seek = SeekBar(this).apply { this.max = max; progress = start }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) { changedValue(progress); updatePreview() }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
            layout.addView(seek)
        }
        slider("Matiz", 360, hsv[0].toInt()) { hsv[0] = it.toFloat() }
        slider("Saturación", 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f }
        slider("Valor", 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f }
        slider("Opacidad", 100, alpha * 100 / 255) { alpha = it * 255 / 100 }
        layout.addView(preview)
        updatePreview()
        AlertDialog.Builder(this)
            .setTitle("Selector de color HSV / alpha")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Copiar código") { _, _ ->
                val color = Color.HSVToColor(alpha, hsv)
                val ass = AssRgba(Color.red(color), Color.green(color), Color.blue(color), alpha).toAss()
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ASS color", ass))
                toast("Código copiado: $ass")
            }
            .setPositiveButton("Aplicar") { _, _ ->
                val color = Color.HSVToColor(alpha, hsv)
                val ass = AssRgba(Color.red(color), Color.green(color), Color.blue(color), alpha).toAss()
                target.setText(ass)
                val prefs = getSharedPreferences("aegi_colors", MODE_PRIVATE)
                val recent = (prefs.getString("recent", "") ?: "").split('|').filter { it.isNotBlank() }
                prefs.edit().putString("recent", (listOf(ass) + recent.filterNot { it == ass }).take(10).joinToString("|")).apply()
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
            background = rounded(Color.rgb(18, 22, 30), 10)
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
        val stepRow = horizontal()
        stepRow.addView(button("←") { x.setText(((x.text.toString().toIntOrNull() ?: 0) - 10).toString()) })
        stepRow.addView(button("↑") { y.setText(((y.text.toString().toIntOrNull() ?: 0) - 10).toString()) })
        stepRow.addView(button("↓") { y.setText(((y.text.toString().toIntOrNull() ?: 0) + 10).toString()) })
        stepRow.addView(button("→") { x.setText(((x.text.toString().toIntOrNull() ?: 0) + 10).toString()) })
        layout.addView(stepRow)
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
        background = rounded(Color.rgb(45, 62, 91), 10)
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
        private val BACKGROUND = Color.rgb(16, 19, 25)
        private val PANEL = Color.rgb(29, 34, 44)
        private val MUTED = Color.rgb(155, 165, 183)
    }
}
