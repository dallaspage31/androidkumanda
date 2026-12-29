package com.kumandan.tv.browser

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.kumandan.tv.R
import com.kumandan.tv.core.BufferAdvisor
import com.kumandan.tv.service.ServiceBridge
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Hardware-accelerated native TV video player built on Media3 ExoPlayer 1.4.1.
 * Features selectable RAM buffer profiles, multi-stream source failover & switching,
 * rotating-token refresh handback, next episode handoff, +85s intro skip, and safe diagnostics.
 */
@OptIn(UnstableApi::class)
class NativePlayerActivity : AppCompatActivity() {

    private lateinit var surfaceContainer: FrameLayout
    private lateinit var surfaceView: SurfaceView
    private lateinit var subtitleText: TextView
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var loadingText: TextView
    private lateinit var hudBadge: TextView
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorDetail: TextView
    private lateinit var btnErrorSwitchSource: Button
    private lateinit var btnNextEpisodePrompt: Button
    private lateinit var osdContainer: FrameLayout
    private lateinit var titleText: TextView
    private lateinit var metaText: TextView
    private lateinit var clockBadge: TextView
    private lateinit var timeCurrent: TextView
    private lateinit var timeTotal: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnPlayPause: Button
    private lateinit var btnRwd: Button
    private lateinit var btnFwd: Button
    private lateinit var btnIntroSkip: Button
    private lateinit var btnRestart: Button
    private lateinit var btnNextEp: Button
    private lateinit var btnSources: Button
    private lateinit var btnBuffer: Button
    private lateinit var btnQuality: Button
    private lateinit var btnAudio: Button
    private lateinit var btnSubtitle: Button
    private lateinit var btnExternal: Button
    private lateinit var btnBack: Button

    private var player: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null

    private var streamList: List<StreamSniffer.CapturedStream> = emptyList()
    private var currentStreamIndex: Int = 0
    private var streamUrl: String = ""
    private var streamKind: StreamSniffer.StreamKind = StreamSniffer.StreamKind.HLS
    private var pageUrl: String = ""
    private var nextEpisodeUrl: String = ""
    private var videoTitle: String = ""
    private var siteName: String = ""
    private var headersMap: Map<String, String> = emptyMap()
    private var subtitles: List<StreamSniffer.CapturedSubtitle> = emptyList()
    private var activeBufferProfile: BufferAdvisor.BufferProfile = BufferAdvisor.PROFILES.first()

    private var lastKnownPositionMs: Long = 0L
    private var lastKnownDurationMs: Long = 0L
    private var retryCount: Int = 0
    private var autoFailoverCount: Int = 0
    private var hasShownResumeToast: Boolean = false
    private var osdVisible: Boolean = false
    private var pendingSeekTargetMs: Long = -1L
    private var lastSeekStepMs: Long = 0L
    private var holdSeekSteps: Int = 0
    private var lastSaveElapsedMs: Long = 0L

    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus: Boolean = false
    private var resumeOnAudioFocusGain: Boolean = false
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val p = player ?: return@OnAudioFocusChangeListener
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (p.isPlaying) {
                    resumeOnAudioFocusGain = true
                    p.pause()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnAudioFocusGain) {
                    resumeOnAudioFocusGain = false
                    p.play()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnAudioFocusGain = false
                p.pause()
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    private val hideHudRunnable = Runnable { hudBadge.visibility = View.GONE }
    private val hideOsdRunnable = Runnable { setOsdVisible(false) }
    private val commitSeekRunnable = Runnable {
        val target = pendingSeekTargetMs
        pendingSeekTargetMs = -1L
        holdSeekSteps = 0
        if (target >= 0L) {
            player?.seekTo(target)
            lastKnownPositionMs = target
            updateProgressUi()
        }
    }
    private val progressTickRunnable = object : Runnable {
        override fun run() {
            val p = player
            if (p != null) {
                if (pendingSeekTargetMs < 0L) {
                    lastKnownPositionMs = p.currentPosition.coerceAtLeast(0L)
                }
                if (p.duration > 0L && p.duration != C.TIME_UNSET) {
                    lastKnownDurationMs = p.duration
                }
                if (osdVisible) {
                    updateProgressUi()
                }
                updateStatsBadge(p)
                updateNextEpisodePromptVisibility()
                val now = SystemClock.elapsedRealtime()
                if (p.isPlaying && now - lastSaveElapsedMs >= 5000L) {
                    lastSaveElapsedMs = now
                    persistProgress()
                }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_native_player)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterImmersiveMode()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        activeBufferProfile = BufferAdvisor.profileFor(
            ServiceBridge.configRepository.currentConfig().playerBufferMb
        )
        parseIntentExtras()
        bindViews()
        setupButtons()
        setupBackHandler()

        if (streamUrl.isBlank()) {
            showError("Yayın adresi boş geldi.")
            return
        }

        val savedPos = ServiceBridge.configRepository.getSavedPositionMs(pageUrl)
        lastKnownPositionMs = savedPos
        initExoPlayer(startPositionMs = savedPos)
        handler.post(progressTickRunnable)
    }

    override fun onResume() {
        super.onResume()
        enterImmersiveMode()
    }

    override fun onPause() {
        persistProgress()
        player?.pause()
        abandonAudioFocus()
        super.onPause()
    }

    override fun onStop() {
        persistProgress()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        persistProgress()
        abandonAudioFocus()
        releasePlayer()
        super.onDestroy()
    }

    private fun parseIntentExtras() {
        streamUrl = intent.getStringExtra(EXTRA_STREAM_URL).orEmpty().trim()
        streamKind = try {
            StreamSniffer.StreamKind.valueOf(
                intent.getStringExtra(EXTRA_STREAM_KIND) ?: StreamSniffer.StreamKind.HLS.name
            )
        } catch (_: Throwable) {
            StreamSniffer.StreamKind.HLS
        }
        pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty().trim()
        nextEpisodeUrl = intent.getStringExtra(EXTRA_NEXT_EP_URL).orEmpty().trim()
        videoTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().trim().ifBlank { "Video" }
        siteName = intent.getStringExtra(EXTRA_SITE_NAME).orEmpty().trim().ifBlank { "Web" }

        val headersJson = intent.getStringExtra(EXTRA_HEADERS_JSON).orEmpty()
        headersMap = if (headersJson.isNotBlank()) {
            try {
                val obj = JSONObject(headersJson)
                val map = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k)
                    if (k.isNotBlank() && v.isNotBlank()) map[k] = v
                }
                map
            } catch (_: Throwable) {
                emptyMap()
            }
        } else {
            emptyMap()
        }

        val parsedStreams = StreamSniffer.parseStreamsJson(intent.getStringExtra(EXTRA_STREAMS_JSON))
        if (parsedStreams.isNotEmpty()) {
            streamList = parsedStreams
            currentStreamIndex = parsedStreams.indexOfFirst { it.url == streamUrl }.takeIf { it >= 0 } ?: 0
            applyActiveStream(streamList[currentStreamIndex])
        } else if (streamUrl.isNotBlank()) {
            val single = StreamSniffer.CapturedStream(
                url = streamUrl,
                kind = streamKind,
                headers = headersMap,
                score = 60,
                hostLabel = siteName
            )
            streamList = listOf(single)
            currentStreamIndex = 0
        }

        val subsJson = intent.getStringExtra(EXTRA_SUBTITLES_JSON).orEmpty()
        subtitles = if (subsJson.isNotBlank()) {
            try {
                val arr = JSONArray(subsJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val u = o.optString("url")
                        if (u.isNotBlank()) {
                            add(
                                StreamSniffer.CapturedSubtitle(
                                    url = u,
                                    label = o.optString("label", "Altyazı"),
                                    language = o.optString("language", "tr"),
                                    mimeType = o.optString("mimeType", MimeTypes.TEXT_VTT)
                                )
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    private fun applyActiveStream(stream: StreamSniffer.CapturedStream) {
        streamUrl = stream.url
        streamKind = stream.kind
        headersMap = stream.headers
        if (::metaText.isInitialized) {
            metaText.text = "$siteName · ${stream.hostLabel} (${streamKind.name}) · ${activeBufferProfile.sizeMb} MB"
        }
    }

    private fun bindViews() {
        surfaceContainer = findViewById(R.id.playerSurfaceContainer)
        surfaceView = findViewById(R.id.playerSurfaceView)
        subtitleText = findViewById(R.id.playerSubtitleText)
        loadingOverlay = findViewById(R.id.playerLoadingOverlay)
        loadingText = findViewById(R.id.playerLoadingText)
        hudBadge = findViewById(R.id.playerHudBadge)
        errorOverlay = findViewById(R.id.playerErrorOverlay)
        errorDetail = findViewById(R.id.playerErrorDetail)
        btnErrorSwitchSource = findViewById(R.id.btnErrorSwitchSource)
        btnNextEpisodePrompt = findViewById(R.id.btnNextEpisodePrompt)
        osdContainer = findViewById(R.id.playerOsdContainer)
        titleText = findViewById(R.id.playerTitleText)
        metaText = findViewById(R.id.playerMetaText)
        clockBadge = findViewById(R.id.playerClockBadge)
        timeCurrent = findViewById(R.id.playerTimeCurrent)
        timeTotal = findViewById(R.id.playerTimeTotal)
        progressBar = findViewById(R.id.playerProgressBar)
        btnPlayPause = findViewById(R.id.btnPlayerPlayPause)
        btnRwd = findViewById(R.id.btnPlayerRwd)
        btnFwd = findViewById(R.id.btnPlayerFwd)
        btnIntroSkip = findViewById(R.id.btnPlayerIntroSkip)
        btnRestart = findViewById(R.id.btnPlayerRestart)
        btnNextEp = findViewById(R.id.btnPlayerNextEp)
        btnSources = findViewById(R.id.btnPlayerSources)
        btnBuffer = findViewById(R.id.btnPlayerBuffer)
        btnQuality = findViewById(R.id.btnPlayerQuality)
        btnAudio = findViewById(R.id.btnPlayerAudio)
        btnSubtitle = findViewById(R.id.btnPlayerSubtitle)
        btnExternal = findViewById(R.id.btnPlayerExternal)
        btnBack = findViewById(R.id.btnPlayerBack)

        titleText.text = videoTitle
        val curHostLabel = streamList.getOrNull(currentStreamIndex)?.hostLabel ?: siteName
        metaText.text = "$siteName · $curHostLabel (${streamKind.name}) · ${activeBufferProfile.sizeMb} MB"
        btnBuffer.text = "Tampon: ${activeBufferProfile.sizeMb}M"
        btnNextEp.visibility = if (nextEpisodeUrl.isNotBlank()) View.VISIBLE else View.GONE
        val hasMultiStreams = streamList.size > 1
        btnSources.visibility = if (hasMultiStreams) View.VISIBLE else View.GONE
        btnSources.text = "Kaynak (${currentStreamIndex + 1}/${streamList.size})"
        btnErrorSwitchSource.visibility = if (hasMultiStreams) View.VISIBLE else View.GONE
    }

    private fun setupButtons() {
        btnPlayPause.setOnClickListener {
            togglePlayPause()
            resetOsdAutoHide()
        }
        btnRwd.setOnClickListener {
            stepSeek(-30_000L, immediate = true)
            resetOsdAutoHide()
        }
        btnFwd.setOnClickListener {
            stepSeek(+30_000L, immediate = true)
            resetOsdAutoHide()
        }
        btnIntroSkip.setOnClickListener {
            stepSeek(+85_000L, immediate = true)
            resetOsdAutoHide()
        }
        btnRestart.setOnClickListener {
            player?.seekTo(0L)
            lastKnownPositionMs = 0L
            showHud("↺ Baştan başlatıldı")
            updateProgressUi()
            resetOsdAutoHide()
        }
        btnNextEp.setOnClickListener { openNextEpisode() }
        btnNextEpisodePrompt.setOnClickListener { openNextEpisode() }
        btnSources.setOnClickListener { showSourcesPicker() }
        btnBuffer.setOnClickListener {
            BufferDialogHelper.showTestAndPickerDialog(this) { newMb ->
                activeBufferProfile = BufferAdvisor.profileFor(newMb)
                btnBuffer.text = "Tampon: ${activeBufferProfile.sizeMb}M"
                val curHostLabel = streamList.getOrNull(currentStreamIndex)?.hostLabel ?: siteName
                metaText.text = "$siteName · $curHostLabel (${streamKind.name}) · ${activeBufferProfile.sizeMb} MB"
                initExoPlayer(startPositionMs = lastKnownPositionMs)
                showHud("Tampon güncellendi: ${activeBufferProfile.sizeMb} MB")
            }
            resetOsdAutoHide()
        }
        btnQuality.setOnClickListener { showQualityPicker() }
        btnAudio.setOnClickListener { showAudioTrackPicker() }
        btnSubtitle.setOnClickListener { showSubtitlePicker() }
        btnExternal.setOnClickListener { openInExternalPlayer() }
        btnBack.setOnClickListener { finishWithSavedProgress() }

        findViewById<Button>(R.id.btnErrorRefreshToken).setOnClickListener {
            requestTokenRefreshInBrowser()
        }
        btnErrorSwitchSource.setOnClickListener {
            showSourcesPicker()
        }
        findViewById<Button>(R.id.btnErrorRetry).setOnClickListener {
            errorOverlay.visibility = View.GONE
            retryCount = 0
            initExoPlayer(startPositionMs = lastKnownPositionMs)
        }
        findViewById<Button>(R.id.btnErrorExternal).setOnClickListener {
            openInExternalPlayer()
        }
        findViewById<Button>(R.id.btnErrorBackToBrowser).setOnClickListener {
            finishWithSavedProgress()
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (osdVisible) {
                    setOsdVisible(false)
                    return
                }
                finishWithSavedProgress()
            }
        })
    }

    private fun initExoPlayer(startPositionMs: Long) {
        releasePlayer()
        errorOverlay.visibility = View.GONE
        loadingOverlay.visibility = View.VISIBLE
        loadingText.text = "Donanım oynatıcı hazırlanıyor (${activeBufferProfile.sizeMb} MB)..."

        val ua = headersMap.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: try {
                android.webkit.WebSettings.getDefaultUserAgent(this)
            } catch (_: Throwable) {
                BrowserActivity.DEFAULT_DESKTOP_UA
            }
        val filteredHeaders = LinkedHashMap<String, String>()
        for ((k, v) in headersMap) {
            if (!k.equals("User-Agent", ignoreCase = true)) {
                filteredHeaders[k] = v
            }
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(ua)
            .setDefaultRequestProperties(filteredHeaders)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(22_000)

        val buf = activeBufferProfile
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                buf.minBufferMs,
                buf.maxBufferMs,
                buf.bufferForPlaybackMs,
                buf.bufferForPlaybackAfterRebufferMs
            )
            .setBackBuffer(buf.backBufferMs, false)
            .setTargetBufferBytes(buf.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val selector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages("tr", "tur", "en")
                .setPreferredTextLanguages("tr", "tur")
                .setMaxVideoSize(1920, 1080)
                .build()
        }
        trackSelector = selector

        val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)

        val exo = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setTrackSelector(selector)
            .setHandleAudioBecomingNoisy(true)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        exo.setAudioAttributes(audioAttrs, false)
        exo.setVideoSurfaceView(surfaceView)

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (errorOverlay.visibility != View.VISIBLE) {
                            loadingText.text = if (retryCount > 0) "Yeniden bağlanıyor..." else "Tamponlanıyor..."
                            loadingOverlay.visibility = View.VISIBLE
                        }
                    }
                    Player.STATE_READY -> {
                        loadingOverlay.visibility = View.GONE
                        errorOverlay.visibility = View.GONE
                        retryCount = 0
                        if (exo.duration > 0L && exo.duration != C.TIME_UNSET) {
                            lastKnownDurationMs = exo.duration
                        }
                        if (!hasShownResumeToast && startPositionMs >= 15_000L) {
                            hasShownResumeToast = true
                            showHud("▶ ${StreamSniffer.formatTimeMs(startPositionMs)} konumundan devam edildi")
                        }
                        updatePlayPauseButton()
                        updateProgressUi()
                    }
                    Player.STATE_ENDED -> {
                        loadingOverlay.visibility = View.GONE
                        lastKnownPositionMs = 0L
                        persistProgress()
                        val hasNext = nextEpisodeUrl.isNotBlank()
                        if (hasNext) {
                            showHud("Bölüm bitti · Sonraki bölüm için OK'a basın")
                        } else {
                            showHud("Bölüm tamamlandı")
                        }
                        setOsdVisible(true, focusNextEp = hasNext)
                        handler.removeCallbacks(hideOsdRunnable)
                        updateNextEpisodePromptVisibility()
                        updatePlayPauseButton()
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayPauseButton()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                applyVideoAspectRatio(videoSize)
            }

            override fun onCues(cueGroup: CueGroup) {
                val joined = cueGroup.cues
                    .mapNotNull { it.text?.toString()?.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                if (joined.isEmpty()) {
                    subtitleText.visibility = View.GONE
                } else {
                    subtitleText.text = joined
                    subtitleText.visibility = View.VISIBLE
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val httpCode = findHttpStatusCode(error)
                val httpLabel = if (httpCode != null) " HTTP $httpCode" else ""
                val safeTarget = StreamSniffer.extractSafeUrlForLog(streamUrl)
                val safeHdrs = StreamSniffer.redactHeadersForLog(headersMap)
                ServiceBridge.logger.log(
                    "STREAM",
                    "Hata:${httpLabel} ${error.errorCodeName} host=$safeTarget retry=$retryCount hdrs=[$safeHdrs]"
                )

                val tokenRejected = httpCode in listOf(401, 403, 410)
                if (!tokenRejected && retryCount < 2) {
                    retryCount++
                    val resumeAt = lastKnownPositionMs.coerceAtLeast(0L)
                    loadingOverlay.visibility = View.VISIBLE
                    loadingText.text = "Yayın yenileniyor ($retryCount/2)..."
                    handler.postDelayed({
                        if (!isFinishing && !isDestroyed) {
                            initExoPlayer(startPositionMs = resumeAt)
                        }
                    }, 1500L)
                    return
                }

                // Try next captured alternate stream automatically before showing error screen
                if (streamList.size > 1 && autoFailoverCount < (streamList.size - 1)) {
                    autoFailoverCount++
                    currentStreamIndex = (currentStreamIndex + 1) % streamList.size
                    val nextStream = streamList[currentStreamIndex]
                    applyActiveStream(nextStream)
                    btnSources.text = "Kaynak (${currentStreamIndex + 1}/${streamList.size})"
                    retryCount = 0
                    showHud("↻ Alternatif kaynağa geçiliyor: ${nextStream.hostLabel}")
                    handler.postDelayed({
                        if (!isFinishing && !isDestroyed) {
                            initExoPlayer(startPositionMs = lastKnownPositionMs.coerceAtLeast(0L))
                        }
                    }, 600L)
                    return
                }

                loadingOverlay.visibility = View.GONE
                val reason = if (httpCode != null) {
                    "HTTP $httpCode (${error.errorCodeName})"
                } else {
                    error.cause?.message ?: error.errorCodeName
                }
                showError(
                    "Akış hatası: $reason\n\n" +
                        "Yayın jetonu (ör. X-Sp) süresi dolmuş olabilir. " +
                        "'Kaynağı Yenile' ile sayfa arka planda tazelenip kaldığın saniyeden açılır."
                )
            }
        })

        val mime = when (streamKind) {
            StreamSniffer.StreamKind.HLS -> MimeTypes.APPLICATION_M3U8
            StreamSniffer.StreamKind.DASH -> MimeTypes.APPLICATION_MPD
            StreamSniffer.StreamKind.MP4 -> MimeTypes.VIDEO_MP4
        }

        val subConfigs = subtitles.mapIndexed { idx, sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(sub.mimeType)
                .setLanguage(sub.language)
                .setLabel(sub.label)
                .setSelectionFlags(if (idx == 0 && sub.language == "tr") C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(streamUrl))
            .setMimeType(mime)
            .setSubtitleConfigurations(subConfigs)
            .build()

        player = exo
        requestAudioFocus()
        exo.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun findHttpStatusCode(error: Throwable?): Int? {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is HttpDataSource.InvalidResponseCodeException) {
                return cur.responseCode
            }
            cur = cur.cause
            depth++
        }
        return null
    }

    private fun showSourcesPicker() {
        if (streamList.size <= 1) {
            Toast.makeText(this, "Bu sayfada tek akış yakalandı.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = streamList.mapIndexed { idx, s ->
            val activeMark = if (idx == currentStreamIndex) " ✓" else ""
            val short = StreamSniffer.extractSafeUrlForLog(s.url)
            "${idx + 1}. [${s.kind.name}] ${s.hostLabel}$activeMark\n$short"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Yayın Kaynağını Değiştir")
            .setItems(labels) { _, which ->
                if (which == currentStreamIndex && errorOverlay.visibility != View.VISIBLE) return@setItems
                currentStreamIndex = which
                autoFailoverCount = 0
                retryCount = 0
                applyActiveStream(streamList[which])
                btnSources.text = "Kaynak (${currentStreamIndex + 1}/${streamList.size})"
                errorOverlay.visibility = View.GONE
                initExoPlayer(startPositionMs = lastKnownPositionMs)
                showHud("Kaynak: ${streamList[which].hostLabel}")
                resetOsdAutoHide()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun requestTokenRefreshInBrowser() {
        persistProgress()
        val data = Intent().apply {
            putExtra(EXTRA_PAGE_URL, pageUrl)
        }
        setResult(RESULT_REFRESH_STREAM, data)
        finish()
    }

    private fun openNextEpisode() {
        if (nextEpisodeUrl.isBlank()) return
        persistProgress()
        val data = Intent().apply {
            putExtra(EXTRA_TARGET_URL, nextEpisodeUrl)
        }
        setResult(RESULT_OPEN_URL, data)
        finish()
    }

    private fun updateNextEpisodePromptVisibility() {
        if (nextEpisodeUrl.isBlank() || errorOverlay.visibility == View.VISIBLE) {
            btnNextEpisodePrompt.visibility = View.GONE
            return
        }
        val nearEnd = lastKnownDurationMs > 120_000L &&
            (lastKnownDurationMs - lastKnownPositionMs) in 0L..40_000L
        val ended = player?.playbackState == Player.STATE_ENDED
        btnNextEpisodePrompt.visibility = if (!osdVisible && (nearEnd || ended)) View.VISIBLE else View.GONE
    }

    private fun applyVideoAspectRatio(videoSize: VideoSize) {
        if (videoSize.width <= 0 || videoSize.height <= 0) return
        val containerW = surfaceContainer.width
        val containerH = surfaceContainer.height
        if (containerW <= 0 || containerH <= 0) return

        val videoRatio = (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
        val viewRatio = containerW.toFloat() / containerH.toFloat()

        val targetW: Int
        val targetH: Int
        if (videoRatio > viewRatio) {
            targetW = containerW
            targetH = (containerW / videoRatio).roundToInt()
        } else {
            targetH = containerH
            targetW = (containerH * videoRatio).roundToInt()
        }

        val lp = surfaceView.layoutParams as? FrameLayout.LayoutParams ?: FrameLayout.LayoutParams(targetW, targetH)
        lp.width = targetW
        lp.height = targetH
        lp.gravity = Gravity.CENTER
        surfaceView.layoutParams = lp
    }

    private fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
            showHud("⏸ Duraklatıldı")
        } else {
            if (p.playbackState == Player.STATE_ENDED) {
                p.seekTo(0L)
            }
            requestAudioFocus()
            p.play()
            showHud("▶ Oynatılıyor")
        }
        updatePlayPauseButton()
    }

    private fun stepSeek(deltaMs: Long, immediate: Boolean) {
        val p = player ?: return
        val dur = if (p.duration > 0L && p.duration != C.TIME_UNSET) p.duration else Long.MAX_VALUE
        val base = if (pendingSeekTargetMs >= 0L) pendingSeekTargetMs else p.currentPosition.coerceAtLeast(0L)
        val target = (base + deltaMs).coerceIn(0L, if (dur == Long.MAX_VALUE) base + deltaMs else dur)

        if (immediate) {
            pendingSeekTargetMs = -1L
            p.seekTo(target)
            lastKnownPositionMs = target
            showHud("${if (deltaMs > 0) "⏩" else "⏪"} ${StreamSniffer.formatTimeMs(target)}")
            updateProgressUi()
            return
        }

        pendingSeekTargetMs = target
        lastKnownPositionMs = target
        val durLabel = if (lastKnownDurationMs > 0L) " / ${StreamSniffer.formatTimeMs(lastKnownDurationMs)}" else ""
        showHud("${if (deltaMs > 0) "⏩" else "⏪"} ${StreamSniffer.formatTimeMs(target)}$durLabel")
        updateProgressUi()
        handler.removeCallbacks(commitSeekRunnable)
        handler.postDelayed(commitSeekRunnable, 380L)
    }

    private fun setOsdVisible(visible: Boolean, focusNextEp: Boolean = false) {
        osdVisible = visible
        osdContainer.visibility = if (visible) View.VISIBLE else View.GONE
        updateNextEpisodePromptVisibility()
        handler.removeCallbacks(hideOsdRunnable)
        if (visible) {
            updatePlayPauseButton()
            updateProgressUi()
            if (focusNextEp && btnNextEp.visibility == View.VISIBLE) {
                btnNextEp.requestFocus()
            } else {
                btnPlayPause.requestFocus()
            }
            resetOsdAutoHide()
        }
    }

    private fun resetOsdAutoHide() {
        handler.removeCallbacks(hideOsdRunnable)
        if (osdVisible && errorOverlay.visibility != View.VISIBLE) {
            handler.postDelayed(hideOsdRunnable, 6500L)
        }
    }

    private fun updatePlayPauseButton() {
        val playing = player?.isPlaying == true
        btnPlayPause.text = if (playing) "⏸ Duraklat" else "▶ Oynat"
    }

    private fun updateProgressUi() {
        val pos = lastKnownPositionMs.coerceAtLeast(0L)
        val dur = lastKnownDurationMs.coerceAtLeast(0L)
        val buffered = (player?.bufferedPosition ?: 0L).coerceAtLeast(0L)

        timeCurrent.text = StreamSniffer.formatTimeMs(pos)
        timeTotal.text = if (dur > 0L) StreamSniffer.formatTimeMs(dur) else "--:--"
        if (dur > 0L) {
            progressBar.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
            progressBar.secondaryProgress = ((buffered * 1000L) / dur).toInt().coerceIn(0, 1000)
        } else {
            progressBar.progress = 0
            progressBar.secondaryProgress = 0
        }
    }

    private fun updateStatsBadge(p: ExoPlayer) {
        val fmt = p.videoFormat
        val resLabel = if (fmt != null && fmt.height > 0) "${fmt.height}p" else "Oto"
        val bufSec = ((p.bufferedPosition - p.currentPosition).coerceAtLeast(0L)) / 1000L
        clockBadge.text = "HW · $resLabel · Tampon: ${bufSec}s (${activeBufferProfile.sizeMb}M)"
    }

    private fun showQualityPicker() {
        val p = player ?: return
        val selector = trackSelector ?: return
        val videoGroups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        val options = mutableListOf("Otomatik (Önerilen)")
        val actions = mutableListOf<() -> Unit>({
            selector.parameters = selector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(1920, 1080)
                .build()
            showHud("Kalite: Otomatik")
        })

        val seenHeights = HashSet<Int>()
        for (group in videoGroups) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                if (fmt.height <= 0 || !seenHeights.add(fmt.height)) continue
                val kbps = if (fmt.bitrate > 0) " (${fmt.bitrate / 1000} kbps)" else ""
                options.add("${fmt.height}p$kbps")
                val targetGroup = group.mediaTrackGroup
                actions.add {
                    selector.parameters = selector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .addOverride(TrackSelectionOverride(targetGroup, i))
                        .build()
                    showHud("Kalite: ${fmt.height}p")
                }
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Video Kalitesi")
            .setItems(options.toTypedArray()) { _, which ->
                actions.getOrNull(which)?.invoke()
                resetOsdAutoHide()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showAudioTrackPicker() {
        val p = player ?: return
        val selector = trackSelector ?: return
        val audioGroups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val options = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        for (group in audioGroups) {
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                val lang = fmt.language?.uppercase() ?: "Bilinmiyor"
                val label = fmt.label?.takeIf { it.isNotBlank() } ?: lang
                val selectedMark = if (group.isTrackSelected(i)) " ✓" else ""
                options.add("$label$selectedMark")
                val targetGroup = group.mediaTrackGroup
                actions.add {
                    selector.parameters = selector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                        .addOverride(TrackSelectionOverride(targetGroup, i))
                        .build()
                    showHud("Ses: $label")
                }
            }
        }

        if (options.isEmpty()) {
            Toast.makeText(this, "Tek ses kanalı mevcut.", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Ses Kanalı / Dublaj")
            .setItems(options.toTypedArray()) { _, which ->
                actions.getOrNull(which)?.invoke()
                resetOsdAutoHide()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showSubtitlePicker() {
        val p = player ?: return
        val selector = trackSelector ?: return
        val textGroups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val options = mutableListOf("Altyazı Kapalı")
        val actions = mutableListOf<() -> Unit>({
            selector.parameters = selector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            subtitleText.visibility = View.GONE
            showHud("Altyazı kapatıldı")
        })

        for (group in textGroups) {
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                val label = fmt.label?.takeIf { it.isNotBlank() }
                    ?: fmt.language?.uppercase()
                    ?: "Altyazı ${options.size}"
                val selectedMark = if (group.isTrackSelected(i)) " ✓" else ""
                options.add("$label$selectedMark")
                val targetGroup = group.mediaTrackGroup
                actions.add {
                    selector.parameters = selector.buildUponParameters()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .addOverride(TrackSelectionOverride(targetGroup, i))
                        .build()
                    showHud("Altyazı: $label")
                }
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Altyazı Seçimi")
            .setItems(options.toTypedArray()) { _, which ->
                actions.getOrNull(which)?.invoke()
                resetOsdAutoHide()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun openInExternalPlayer() {
        persistProgress()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(streamUrl), StreamSniffer.mimeTypeFor(streamKind))
            putExtra("title", videoTitle)
            if (lastKnownPositionMs > 5_000L) {
                putExtra("position", lastKnownPositionMs.toInt())
            }
            val flatHeaders = StreamSniffer.flattenHeaders(headersMap)
            if (flatHeaders.isNotEmpty()) {
                putExtra("headers", flatHeaders)
            }
        }
        try {
            startActivity(Intent.createChooser(intent, "Dış Oynatıcı Seç (VLC / Just / Kodi / Nova)"))
        } catch (_: Throwable) {
            Toast.makeText(this, "TV'de uyumlu dış video oynatıcı bulunamadı.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showHud(text: String) {
        hudBadge.text = text
        hudBadge.visibility = View.VISIBLE
        handler.removeCallbacks(hideHudRunnable)
        handler.postDelayed(hideHudRunnable, 2200L)
    }

    private fun showError(msg: String) {
        loadingOverlay.visibility = View.GONE
        osdContainer.visibility = View.GONE
        btnNextEpisodePrompt.visibility = View.GONE
        osdVisible = false
        errorDetail.text = msg
        errorOverlay.visibility = View.VISIBLE
        findViewById<Button>(R.id.btnErrorRefreshToken).requestFocus()
    }

    private fun persistProgress() {
        if (pageUrl.isBlank()) return
        val pos = lastKnownPositionMs.coerceAtLeast(0L)
        val dur = lastKnownDurationMs.coerceAtLeast(0L)
        if (pos >= 10_000L || dur > 0L) {
            ServiceBridge.configRepository.updateWatchProgress(
                pageUrl = pageUrl,
                title = videoTitle,
                siteName = siteName,
                positionMs = pos,
                durationMs = dur
            )
        }
    }

    private fun finishWithSavedProgress() {
        persistProgress()
        finish()
    }

    private fun releasePlayer() {
        player?.let { p ->
            try {
                if (p.currentPosition > 0L) lastKnownPositionMs = p.currentPosition
                if (p.duration > 0L && p.duration != C.TIME_UNSET) lastKnownDurationMs = p.duration
                p.release()
            } catch (_: Throwable) {
            }
        }
        player = null
        trackSelector = null
    }

    private fun requestAudioFocus() {
        if (hasAudioFocus) return
        val am = audioManager ?: return
        try {
            val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AndroidAudioAttributes.Builder()
                            .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                            .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MOVIE)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(audioFocusListener)
                    .build().also { audioFocusRequest = it }
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
            hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        } catch (_: Throwable) {
        }
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        } catch (_: Throwable) {
        }
        hasAudioFocus = false
    }

    private fun enterImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val action = event.action

        if (errorOverlay.visibility == View.VISIBLE) {
            return super.dispatchKeyEvent(event)
        }

        if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    requestAudioFocus()
                    player?.play()
                    showHud("▶ Oynatılıyor")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    player?.pause()
                    showHud("⏸ Duraklatıldı")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    finishWithSavedProgress()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    stepSeek(+30_000L, immediate = true)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    stepSeek(-30_000L, immediate = true)
                    return true
                }
                KeyEvent.KEYCODE_MENU -> {
                    setOsdVisible(!osdVisible)
                    return true
                }
            }
        }

        if (osdVisible) {
            if (action == KeyEvent.ACTION_DOWN) resetOsdAutoHide()
            return super.dispatchKeyEvent(event)
        }

        if (action == KeyEvent.ACTION_DOWN) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (event.repeatCount == 0) {
                        if (btnNextEpisodePrompt.visibility == View.VISIBLE) {
                            openNextEpisode()
                        } else {
                            togglePlayPause()
                        }
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val now = SystemClock.uptimeMillis()
                    if (event.repeatCount == 0) {
                        holdSeekSteps = 0
                    } else if (now - lastSeekStepMs < 140L) {
                        return true
                    }
                    lastSeekStepMs = now
                    holdSeekSteps++
                    val magnitude = when {
                        holdSeekSteps > 14 -> 60_000L
                        holdSeekSteps > 6 -> 30_000L
                        else -> 10_000L
                    }
                    val dir = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1L else -1L
                    stepSeek(dir * magnitude, immediate = false)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (event.repeatCount == 0) setOsdVisible(true)
                    return true
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val EXTRA_STREAM_URL = "extra_stream_url"
        const val EXTRA_STREAM_KIND = "extra_stream_kind"
        const val EXTRA_HEADERS_JSON = "extra_headers_json"
        const val EXTRA_STREAMS_JSON = "extra_streams_json"
        const val EXTRA_SUBTITLES_JSON = "extra_subtitles_json"
        const val EXTRA_PAGE_URL = "extra_page_url"
        const val EXTRA_NEXT_EP_URL = "extra_next_ep_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SITE_NAME = "extra_site_name"
        const val EXTRA_TARGET_URL = "extra_target_url"

        const val RESULT_REFRESH_STREAM = 101
        const val RESULT_OPEN_URL = 102

        fun createIntent(
            context: Context,
            stream: StreamSniffer.CapturedStream,
            allStreams: List<StreamSniffer.CapturedStream>,
            subtitles: List<StreamSniffer.CapturedSubtitle>,
            pageUrl: String,
            nextEpisodeUrl: String?,
            title: String,
            siteName: String
        ): Intent {
            val headersObj = JSONObject()
            for ((k, v) in stream.headers) {
                headersObj.put(k, v)
            }
            val subsArr = JSONArray()
            for (s in subtitles) {
                subsArr.put(
                    JSONObject().apply {
                        put("url", s.url)
                        put("label", s.label)
                        put("language", s.language)
                        put("mimeType", s.mimeType)
                    }
                )
            }
            val sortedStreams = allStreams.sortedByDescending { it.score }
            return Intent(context, NativePlayerActivity::class.java).apply {
                putExtra(EXTRA_STREAM_URL, stream.url)
                putExtra(EXTRA_STREAM_KIND, stream.kind.name)
                putExtra(EXTRA_HEADERS_JSON, headersObj.toString())
                putExtra(EXTRA_STREAMS_JSON, StreamSniffer.serializeStreamsJson(sortedStreams))
                putExtra(EXTRA_SUBTITLES_JSON, subsArr.toString())
                putExtra(EXTRA_PAGE_URL, pageUrl)
                putExtra(EXTRA_NEXT_EP_URL, nextEpisodeUrl.orEmpty())
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SITE_NAME, siteName)
            }
        }
    }
}
