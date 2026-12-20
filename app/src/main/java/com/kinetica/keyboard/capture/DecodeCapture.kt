package com.kinetica.keyboard.capture

import com.kinetica.keyboard.engine.Alphabet
import com.kinetica.keyboard.engine.DecodeReport
import com.kinetica.keyboard.engine.GestureEngine
import com.kinetica.keyboard.engine.KeyboardGeometry
import com.kinetica.keyboard.engine.KineticaConstants
import com.kinetica.keyboard.engine.models.ContactEnd
import com.kinetica.keyboard.engine.models.ContactSegment
import com.kinetica.keyboard.engine.models.InputToken
import com.kinetica.keyboard.engine.models.KeyContact
import com.kinetica.keyboard.engine.models.PathPoint
import com.kinetica.keyboard.engine.models.PointerAction
import com.kinetica.keyboard.engine.models.PointerEvent
import com.kinetica.keyboard.engine.models.StreamId
import com.kinetica.keyboard.engine.models.SwipeToken
import com.kinetica.keyboard.engine.models.TapToken
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

internal const val DECODE_CAPTURE_FORMAT = "kinetica-decode-capture"
internal const val DECODE_CAPTURE_VERSION = 1

@Serializable
internal data class DecodeCapture(
    val format: String = DECODE_CAPTURE_FORMAT,
    val version: Int = DECODE_CAPTURE_VERSION,
    val appVersion: String,
    val engineBuildId: String,
    val modelRevision: String,
    val scope: CaptureScope,
    val layout: CapturedLayout,
    val environment: CapturedEnvironment,
    val events: List<CapturedPointerEvent>,
    val observed: CapturedResult,
    /** Only populated by an explicit user confirmation at export time. */
    val label: CapturedLabel? = null,
    /** Observed ranking only. The personal dictionary and surrounding text are never serialized. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val inspection: DecodeReport? = null,
)

@Serializable
internal data class CapturedLabel(
    val intendedWord: String,
    val source: CapturedLabelSource = CapturedLabelSource.USER_CONFIRMED,
)

@Serializable
internal enum class CapturedLabelSource {
    @SerialName("user-confirmed") USER_CONFIRMED,
}

/** An annotation never changes what the original gesture or replay observed. */
internal object CaptureLabels {
    fun withIntendedWord(capture: DecodeCapture, input: String): DecodeCapture =
        capture.copy(label = CapturedLabel(input.trim())).also(CaptureValidator::validate)
}

@Serializable
internal enum class CaptureScope {
    @SerialName("trajectory") TRAJECTORY,
    @SerialName("ranking") RANKING,
}

@Serializable
internal enum class CapturedPointerAction {
    @SerialName("down") DOWN,
    @SerialName("move") MOVE,
    @SerialName("up") UP,
    @SerialName("cancel") CANCEL,
    @SerialName("sample") SAMPLE,
    @SerialName("discard") DISCARD,
}

@Serializable
internal data class CapturedPointerEvent(
    val timeMs: Long,
    val pointerId: Int,
    val action: CapturedPointerAction,
    val xKw: Float,
    val yKw: Float,
)

@Serializable
internal data class CapturedLayout(
    val unit: String = "key-width",
    val midlineKw: Float,
    val letterKeys: List<CapturedLetterKey>,
    val script: String = "latin",
) {
    fun toGeometry(): KeyboardGeometry = KeyboardGeometry.fromKeyWidths(
        midlineKw,
        letterKeys.map { KeyboardGeometry.LetterKey(it.code, it.leftKw, it.topKw, it.rightKw, it.bottomKw) },
        Alphabet.forScript(script),
    )

    companion object {
        fun fromGeometry(geometry: KeyboardGeometry): CapturedLayout = CapturedLayout(
            midlineKw = geometry.midlineKw,
            script = geometry.alphabet.script,
            letterKeys = geometry.letterKeys().map {
                CapturedLetterKey(it.code, it.left, it.top, it.right, it.bottom)
            },
        )
    }
}

@Serializable
internal data class CapturedLetterKey(
    val code: Int,
    val leftKw: Float,
    val topKw: Float,
    val rightKw: Float,
    val bottomKw: Float,
)

@Serializable
internal data class CapturedDecoderConfig(
    val revision: String = "gesture-engine-v1",
    val tapMaxDispKw: Float,
    val maxPointers: Int,
    /** Segment ids are monotonic across words in one live GestureEngine. */
    val firstSegmentId: Long = 0L,
    val maxMotorExpandedStates: Int = Int.MAX_VALUE,
    val maxSpellingPaths: Int = Int.MAX_VALUE,
    val maxPhysicalSpellingLength: Int = Int.MAX_VALUE,
    val maxAssignmentsPerPath: Int = Int.MAX_VALUE,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val maxLongAssignmentsPerPath: Int = maxAssignmentsPerPath,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val maxHypothesesPerPath: Int = Int.MAX_VALUE,
)

@Serializable
internal data class CapturedIntegrationReplay(
    val methodRevision: String,
    val randomizationSeed: Long? = null,
)

@Serializable
internal data class CapturedContext(
    val digest: String,
)

@Serializable
internal data class CapturedEnvironment(
    val languages: List<String> = emptyList(),
    val decoderConfig: CapturedDecoderConfig,
    val integrationReplay: CapturedIntegrationReplay,
    val lexiconDigests: Map<String, String> = emptyMap(),
    val languageModelDigest: String? = null,
    val context: CapturedContext? = null,
    val personalizationDigest: String? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val fixedPrefix: String = "",
)

@Serializable
internal enum class CapturedTokenKind {
    @SerialName("tap") TAP,
    @SerialName("swipe") SWIPE,
}

@Serializable
internal data class CapturedPoint(val xKw: Float, val yKw: Float, val timeMs: Long)

@Serializable
internal data class CapturedKeyContact(val code: Int, val enterMs: Long, val exitMs: Long)

@Serializable
internal data class CapturedDwell(val startIndex: Int, val endIndex: Int, val enterMs: Long, val exitMs: Long)

@Serializable
internal data class CapturedToken(
    val kind: CapturedTokenKind,
    val stream: String,
    val startMs: Long,
    val endMs: Long,
    val code: Int? = null,
    val xKw: Float? = null,
    val yKw: Float? = null,
    val longPress: Boolean = false,
    val rawPath: List<CapturedPoint> = emptyList(),
    val keyContacts: List<CapturedKeyContact> = emptyList(),
    val arcLengthKw: Float? = null,
    val dwells: List<CapturedDwell> = emptyList(),
)

@Serializable
internal enum class CapturedContactEnd {
    @SerialName("up") UP,
    @SerialName("cancel") CANCEL,
    @SerialName("discarded") DISCARDED,
}

@Serializable
internal data class CapturedContact(
    val segmentId: Long,
    val pointerId: Int,
    val lane: Int,
    val samples: List<CapturedPoint>,
    val end: CapturedContactEnd,
)

@Serializable
internal data class CapturedResult(
    val tokens: List<CapturedToken> = emptyList(),
    val contacts: List<CapturedContact> = emptyList(),
    val allPointersUpCount: Int = 0,
) {
    fun liftedSegmentIds(): List<Long> =
        contacts.mapNotNull { if (it.end == CapturedContactEnd.UP) it.segmentId else null }

    companion object {
        fun fromEngine(
            tokens: List<InputToken>,
            contacts: List<ContactSegment>,
            allPointersUpCount: Int,
        ): CapturedResult = CapturedResult(
            tokens = tokens.map(::capturedToken),
            contacts = contacts.map(::capturedContact),
            allPointersUpCount = allPointersUpCount,
        )

        private fun capturedToken(token: InputToken): CapturedToken = when (token) {
            is TapToken -> CapturedToken(
                kind = CapturedTokenKind.TAP,
                stream = token.streamId.name,
                startMs = token.tStart,
                endMs = token.tEnd,
                code = token.code,
                xKw = token.x,
                yKw = token.y,
                longPress = token.longPress,
            )
            is SwipeToken -> CapturedToken(
                kind = CapturedTokenKind.SWIPE,
                stream = token.streamId.name,
                startMs = token.tStart,
                endMs = token.tEnd,
                rawPath = token.rawPath.map { capturedPoint(it) },
                keyContacts = token.keyContacts.map(::capturedKeyContact),
                arcLengthKw = token.arcLen,
                dwells = token.dwells.map {
                    CapturedDwell(it.enterIdx, it.exitIdx, it.tEnter, it.tExit)
                },
            )
        }

        private fun capturedContact(contact: ContactSegment): CapturedContact = CapturedContact(
            segmentId = contact.id.value,
            pointerId = contact.pointerId,
            lane = contact.observedLane?.value ?: error("An observed contact must have a routing lane"),
            samples = contact.samples.map { capturedPoint(it) },
            end = when (contact.end) {
                ContactEnd.UP -> CapturedContactEnd.UP
                ContactEnd.CANCEL -> CapturedContactEnd.CANCEL
                ContactEnd.DISCARDED -> CapturedContactEnd.DISCARDED
                null -> error("An observed contact must have ended")
            },
        )

        private fun capturedPoint(point: PathPoint): CapturedPoint =
            CapturedPoint(point.x, point.y, point.t)

        private fun capturedPoint(point: com.kinetica.keyboard.engine.models.PointerSample): CapturedPoint =
            CapturedPoint(point.x, point.y, point.timeMs)

        private fun capturedKeyContact(contact: KeyContact): CapturedKeyContact =
            CapturedKeyContact(contact.code, contact.tEnter, contact.tExit)
    }
}

internal enum class EnvironmentComponent {
    ENGINE_BUILD,
    MODEL_REVISION,
    DECODER_CONFIG,
    INTEGRATION_RANDOMIZATION,
    LAYOUT,
    LEXICON,
    LANGUAGE_MODEL,
    CONTEXT,
    PERSONALIZATION,
    FIXED_PREFIX,
}

internal data class ReplayEnvironment(
    val engineBuildId: String,
    val modelRevision: String,
    val decoderConfig: CapturedDecoderConfig,
    val integrationReplay: CapturedIntegrationReplay,
    val layout: CapturedLayout,
    val languages: List<String>,
    val lexiconDigests: Map<String, String>,
    val languageModelDigest: String?,
    val context: CapturedContext?,
    val personalizationDigest: String?,
    val fixedPrefix: String = "",
) {
    companion object {
        fun fromCapture(capture: DecodeCapture): ReplayEnvironment = ReplayEnvironment(
            capture.engineBuildId,
            capture.modelRevision,
            capture.environment.decoderConfig,
            capture.environment.integrationReplay,
            capture.layout,
            capture.environment.languages,
            capture.environment.lexiconDigests,
            capture.environment.languageModelDigest,
            capture.environment.context,
            capture.environment.personalizationDigest,
            capture.environment.fixedPrefix,
        )
    }
}

internal data class ReplayFidelity(
    val scope: CaptureScope,
    val trajectoryExact: Boolean,
    val mismatches: Set<EnvironmentComponent>,
    val rankingExact: Boolean,
)

internal data class CaptureReplayResult(
    val result: CapturedResult,
    val observedMatches: Boolean,
    val fidelity: ReplayFidelity,
    /** Raw tokens produced by the replayed engine, including their original contacts. */
    val engineTokens: List<InputToken>,
)

internal class InvalidCaptureException(message: String) : IllegalArgumentException(message)

internal class UnsupportedCaptureVersionException(message: String) : IllegalArgumentException(message)

internal object CaptureValidator {
    fun validate(capture: DecodeCapture): DecodeCapture {
        requireValid(capture.format == DECODE_CAPTURE_FORMAT, "Unsupported capture format")
        requireValid(capture.version == DECODE_CAPTURE_VERSION, "Unsupported capture version ${capture.version}")
        requireValid(capture.appVersion.isNotBlank(), "appVersion must not be blank")
        requireValid(capture.engineBuildId.isNotBlank(), "engineBuildId must not be blank")
        requireValid(capture.modelRevision.isNotBlank(), "modelRevision must not be blank")
        val alphabet = Alphabet.ALL.firstOrNull { it.script == capture.layout.script }
            ?: throw InvalidCaptureException("unknown layout script")
        validateLayout(capture.layout, alphabet)
        validateEnvironment(capture.environment, alphabet)
        validateEvents(capture.events)
        validateResult(capture.observed, alphabet)
        capture.inspection?.let { report ->
            val ids = capture.observed.liftedSegmentIds()
            requireValid(ids.isNotEmpty() && ids == report.segmentIds, "inspection refers to different contacts")
            requireValid(report.generation >= 0 && report.orders >= 0, "invalid inspection counters")
            requireValid(report.activePassNs.values.all { it >= 0 } && report.durationsNs.values.all { it >= 0 },
                "negative inspection duration")
        }
        capture.label?.let { validateLabel(it) }
        return capture
    }

    private fun validateLabel(label: CapturedLabel) {
        val word = label.intendedWord
        requireValid(word.length in 1..64 && word == word.trim() &&
            word.none { it.isWhitespace() || Character.isISOControl(it) ||
                Character.getType(it) == Character.FORMAT.toInt() },
            "intended word must be one visible word of at most 64 characters")
        requireValid(word.indices.all { index ->
            !Character.isHighSurrogate(word[index]) ||
                (index + 1 < word.length && Character.isLowSurrogate(word[index + 1]))
        } && word.indices.all { index ->
            !Character.isLowSurrogate(word[index]) ||
                (index > 0 && Character.isHighSurrogate(word[index - 1]))
        }, "intended word has an invalid Unicode surrogate")
    }

    private fun validateLayout(layout: CapturedLayout, alphabet: Alphabet) {
        requireValid(layout.unit == "key-width", "Unsupported layout unit")
        requireValid(layout.midlineKw.isFinite(), "midlineKw must be finite")
        requireValid(layout.letterKeys.isNotEmpty(), "layout must contain a letter key")
        val codes = HashSet<Int>()
        for (key in layout.letterKeys) {
            requireValid(key.code in 0 until alphabet.letterCount, "layout key code is outside the alphabet")
            requireValid(codes.add(key.code), "layout contains a duplicate key code")
            val values = floatArrayOf(key.leftKw, key.topKw, key.rightKw, key.bottomKw)
            requireValid(values.all(Float::isFinite), "layout key coordinates must be finite")
            requireValid(key.leftKw < key.rightKw && key.topKw < key.bottomKw, "layout key rectangle is empty")
        }
    }

    private fun validateEnvironment(environment: CapturedEnvironment, alphabet: Alphabet) {
        requireValid(environment.fixedPrefix.length <= KineticaConstants.MAX_WORD_LEN &&
            environment.fixedPrefix.all(alphabet::isLetter), "fixedPrefix is invalid")
        val config = environment.decoderConfig
        requireValid(config.revision.isNotBlank(), "decoder config revision must not be blank")
        requireValid(config.tapMaxDispKw.isFinite() && config.tapMaxDispKw >= 0f, "tapMaxDispKw is invalid")
        requireValid(config.maxPointers in 1..2, "maxPointers is invalid")
        requireValid(config.firstSegmentId >= 0L, "firstSegmentId is invalid")
        requireValid(config.maxMotorExpandedStates >= 0, "maxMotorExpandedStates is invalid")
        requireValid(config.maxSpellingPaths > 0, "maxSpellingPaths is invalid")
        requireValid(config.maxPhysicalSpellingLength > 0, "maxPhysicalSpellingLength is invalid")
        requireValid(config.maxAssignmentsPerPath > 0, "maxAssignmentsPerPath is invalid")
        requireValid(config.maxLongAssignmentsPerPath > 0, "maxLongAssignmentsPerPath is invalid")
        requireValid(config.maxHypothesesPerPath > 0, "maxHypothesesPerPath is invalid")
        requireValid(environment.integrationReplay.methodRevision.isNotBlank(), "integration method revision is blank")
        requireValid(environment.languages.all(String::isNotBlank), "language identifiers must not be blank")
        requireValid(environment.context?.digest?.isNotBlank() != false, "context digest must not be blank")
        requireValid(environment.lexiconDigests.keys.all(String::isNotBlank), "lexicon language is blank")
        requireValid(environment.lexiconDigests.values.all(String::isNotBlank), "lexicon digest is blank")
    }

    private fun validateEvents(events: List<CapturedPointerEvent>) {
        val active = HashMap<Int, CapturedPointerEvent>()
        var previousTime = 0L
        for ((index, event) in events.withIndex()) {
            val id = event.pointerId
            requireValid(id in 0 until 64, "event $index has an invalid pointer id")
            // DISCARD repeats this pointer's last sample, which can predate the other thumb's.
            if (event.action == CapturedPointerAction.DISCARD) {
                val last = active.remove(id)
                requireValid(last != null && event.timeMs == last.timeMs &&
                    event.xKw == last.xKw && event.yKw == last.yKw,
                    "event $index discards a missing or different sample")
                continue
            }
            requireValid(event.timeMs >= previousTime, "event $index moves time backwards")
            previousTime = event.timeMs
            requireValid(event.xKw.isFinite() && event.yKw.isFinite(), "event $index has a non-finite coordinate")
            if (event.action == CapturedPointerAction.DOWN) {
                requireValid(id !in active, "event $index repeats DOWN")
            } else {
                requireValid(id in active, "event $index uses an inactive pointer")
            }
            if (event.action == CapturedPointerAction.UP || event.action == CapturedPointerAction.CANCEL) {
                active.remove(id)
            } else {
                active[id] = event
            }
        }
        requireValid(active.isEmpty(), "capture ends with active pointers")
    }

    private fun validateResult(result: CapturedResult, alphabet: Alphabet) {
        requireValid(result.allPointersUpCount >= 0, "allPointersUpCount is negative")
        for (token in result.tokens) {
            requireValid(token.stream == StreamId.LEFT.name || token.stream == StreamId.RIGHT.name, "token stream is invalid")
            requireValid(token.startMs >= 0L && token.endMs >= token.startMs, "token timing is invalid")
            when (token.kind) {
                CapturedTokenKind.TAP -> {
                    requireValid(token.code in 0 until alphabet.letterCount, "tap code is invalid")
                    requireValid(token.xKw?.isFinite() == true && token.yKw?.isFinite() == true, "tap point is invalid")
                    requireValid(token.rawPath.isEmpty() && token.keyContacts.isEmpty(), "tap contains swipe data")
                }
                CapturedTokenKind.SWIPE -> {
                    requireValid(token.code == null && token.xKw == null && token.yKw == null, "swipe contains tap data")
                    requireValid(token.rawPath.isNotEmpty(), "swipe path is empty")
                    requireValid(token.arcLengthKw?.let { it.isFinite() && it >= 0f } == true, "swipe arc length is invalid")
                    validatePoints(token.rawPath)
                    for (contact in token.keyContacts) {
                        requireValid(contact.code in 0 until alphabet.letterCount, "swipe contact code is invalid")
                        requireValid(contact.enterMs >= token.startMs && contact.exitMs >= contact.enterMs, "swipe contact timing is invalid")
                    }
                }
            }
        }
        for (contact in result.contacts) {
            requireValid(contact.segmentId >= 0L, "contact segment id is negative")
            requireValid(contact.pointerId in 0 until 64 && contact.lane in 0..1, "contact identity is invalid")
            requireValid(contact.samples.isNotEmpty(), "contact has no samples")
            validatePoints(contact.samples)
        }
    }

    private fun validatePoints(points: List<CapturedPoint>) {
        var previous = 0L
        for ((index, point) in points.withIndex()) {
            requireValid(point.xKw.isFinite() && point.yKw.isFinite(), "point $index has a non-finite coordinate")
            requireValid(point.timeMs >= previous, "point $index moves time backwards")
            previous = point.timeMs
        }
    }

    private fun requireValid(condition: Boolean, message: String) {
        if (!condition) throw InvalidCaptureException(message)
    }
}

internal object CaptureCodec {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(capture: DecodeCapture): String {
        CaptureValidator.validate(capture)
        return json.encodeToString(DecodeCapture.serializer(), capture)
    }

    fun encodeUtf8(capture: DecodeCapture): ByteArray = encode(capture).toByteArray(Charsets.UTF_8)

    fun decode(text: String): DecodeCapture {
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw InvalidCaptureException("Capture is not valid JSON: ${e.message}")
        }
        requireHeader(root)
        val capture = try {
            json.decodeFromJsonElement(DecodeCapture.serializer(), root)
        } catch (e: SerializationException) {
            throw InvalidCaptureException("Capture schema is invalid: ${e.message}")
        }
        return CaptureValidator.validate(capture)
    }

    fun decodeUtf8(bytes: ByteArray): DecodeCapture {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            throw InvalidCaptureException("Capture is not valid UTF-8")
        }
        return decode(text)
    }

    private fun requireHeader(root: JsonElement) {
        val objectRoot = root as? JsonObject ?: throw InvalidCaptureException("Capture root must be an object")
        val format = (objectRoot["format"] as? JsonPrimitive)?.contentOrNull
            ?: throw InvalidCaptureException("Capture format is missing")
        if (format != DECODE_CAPTURE_FORMAT) throw InvalidCaptureException("Unsupported capture format: $format")
        val versionPrimitive = objectRoot["version"] as? JsonPrimitive
            ?: throw InvalidCaptureException("Capture version is missing")
        val version = versionPrimitive.intOrNull
            ?: throw InvalidCaptureException("Capture version is not an integer")
        if (version > DECODE_CAPTURE_VERSION) {
            throw UnsupportedCaptureVersionException("Capture version $version is newer than $DECODE_CAPTURE_VERSION")
        }
        if (version < 1) throw InvalidCaptureException("Capture version $version is invalid")
    }
}

internal class CaptureRecorder(
    private val appVersion: String,
    private val engineBuildId: String,
    private val modelRevision: String,
    private val scope: CaptureScope,
    private val layout: CapturedLayout,
    private val environment: CapturedEnvironment,
) : GestureEngine.InputObserver {
    private val events = ArrayList<CapturedPointerEvent>()
    val eventCount: Int get() = events.size

    override fun onInput(event: PointerEvent) {
        events += CapturedPointerEvent(
            timeMs = event.timeMs,
            pointerId = event.pointerId,
            action = when (event.action) {
                PointerAction.DOWN -> CapturedPointerAction.DOWN
                PointerAction.MOVE -> CapturedPointerAction.MOVE
                PointerAction.UP -> CapturedPointerAction.UP
                PointerAction.CANCEL -> CapturedPointerAction.CANCEL
                PointerAction.SAMPLE -> CapturedPointerAction.SAMPLE
                PointerAction.DISCARD -> CapturedPointerAction.DISCARD
            },
            xKw = event.xKw,
            yKw = event.yKw,
        )
    }

    fun snapshot(observed: CapturedResult): DecodeCapture = DecodeCapture(
        appVersion = appVersion,
        engineBuildId = engineBuildId,
        modelRevision = modelRevision,
        scope = scope,
        layout = layout,
        environment = environment.copy(decoderConfig = environment.decoderConfig.copy(
            firstSegmentId = observed.contacts.minOfOrNull { it.segmentId }
                ?: environment.decoderConfig.firstSegmentId)),
        events = events.toList(),
        observed = observed,
    )
}

internal object CaptureReplay {
    fun replay(capture: DecodeCapture, environment: ReplayEnvironment? = null): CaptureReplayResult {
        CaptureValidator.validate(capture)
        val tokens = ArrayList<InputToken>()
        val contacts = ArrayList<ContactSegment>()
        var allPointersUp = 0
        val engine = GestureEngine(object : GestureEngine.Listener {
            override fun onTokenFinalized(token: InputToken) { tokens += token }
            override fun onKeyTransition(streamId: StreamId, code: Int) = Unit
            override fun onAllPointersUp() { allPointersUp++ }
            override fun onContactEnded(contact: ContactSegment) { contacts += contact }
        }, captureContacts = true)
        engine.maxPointers = capture.environment.decoderConfig.maxPointers
        engine.setFirstSegmentIdForReplay(capture.environment.decoderConfig.firstSegmentId)
        val geometry = capture.layout.toGeometry()
        engine.setGeometry(geometry, capture.environment.decoderConfig.tapMaxDispKw * geometry.keyWidthPx)
        for ((index, event) in capture.events.withIndex()) {
            when (event.action) {
                CapturedPointerAction.DOWN -> {
                    if (!engine.onPointerDownKw(event.pointerId, event.xKw, event.yKw, event.timeMs)) {
                        throw InvalidCaptureException("Replay rejected DOWN at event $index")
                    }
                }
                CapturedPointerAction.MOVE -> engine.onPointerMoveKw(event.pointerId, event.xKw, event.yKw, event.timeMs)
                CapturedPointerAction.SAMPLE -> engine.onPointerSampleKw(event.pointerId, event.xKw, event.yKw, event.timeMs)
                CapturedPointerAction.UP -> engine.onPointerUpKw(event.pointerId, event.xKw, event.yKw, event.timeMs)
                CapturedPointerAction.CANCEL -> engine.onPointerCancelKw(event.pointerId, event.xKw, event.yKw, event.timeMs)
                CapturedPointerAction.DISCARD -> engine.cancelPointer(event.pointerId)
            }
        }
        val result = CapturedResult.fromEngine(tokens, contacts, allPointersUp)
        val mismatches = environment?.let { mismatches(capture, it) } ?: EnvironmentComponent.entries.toSet()
        val trajectoryExact = result == capture.observed
        val rankingExact = capture.scope == CaptureScope.RANKING && trajectoryExact && environment != null && mismatches.isEmpty()
        return CaptureReplayResult(
            result = result,
            observedMatches = trajectoryExact,
            fidelity = ReplayFidelity(capture.scope, trajectoryExact, mismatches, rankingExact),
            engineTokens = tokens.toList(),
        )
    }

    private fun mismatches(capture: DecodeCapture, environment: ReplayEnvironment): Set<EnvironmentComponent> {
        val result = LinkedHashSet<EnvironmentComponent>()
        if (capture.engineBuildId != environment.engineBuildId) result += EnvironmentComponent.ENGINE_BUILD
        if (capture.modelRevision != environment.modelRevision) result += EnvironmentComponent.MODEL_REVISION
        if (capture.environment.decoderConfig != environment.decoderConfig) result += EnvironmentComponent.DECODER_CONFIG
        if (capture.environment.integrationReplay != environment.integrationReplay) result += EnvironmentComponent.INTEGRATION_RANDOMIZATION
        if (capture.layout != environment.layout) result += EnvironmentComponent.LAYOUT
        if (capture.environment.languages != environment.languages || capture.environment.lexiconDigests != environment.lexiconDigests) {
            result += EnvironmentComponent.LEXICON
        }
        if (capture.environment.languageModelDigest != environment.languageModelDigest) result += EnvironmentComponent.LANGUAGE_MODEL
        if (capture.environment.context != environment.context) result += EnvironmentComponent.CONTEXT
        if (capture.environment.personalizationDigest != environment.personalizationDigest) result += EnvironmentComponent.PERSONALIZATION
        if (capture.environment.fixedPrefix != environment.fixedPrefix) result += EnvironmentComponent.FIXED_PREFIX
        return result
    }
}
