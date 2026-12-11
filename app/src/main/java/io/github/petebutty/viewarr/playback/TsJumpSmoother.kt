package io.github.petebutty.viewarr.playback

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.TsExtractor

/**
 * A live stream whose timestamps jump part-way (a provider's or Dispatcharr's reconnect upstream sends on from a
 * different point, 30 s back or hours on) carried through without a stall: everything after the jump is shifted back
 * into line with what came before, as mpv does ("Reset playback due to audio timestamp reset").
 *
 * The built-in player can't carry on across such a jump by itself: it stuck (loading on an AM9, a frozen picture with
 * the sound going on on a Fire TV) until the stuck-loading or frozen-picture check reconnected 6 to 8 s later (report
 * VT-hrIPu, 2026-12-11; rebuilt as a test stream jumping back 31.6 s). Reconnecting at once doesn't help: Dispatcharr
 * starts a new client a few seconds back, on the same jump.
 *
 * How: the transport stream reader's sample times pass through here. A picture or sound sample over 2 s before, or
 * over 10 s after, the latest of its track is a jump: one shift is worked out from the first track to meet it and the
 * other track takes the same shift when it meets its own (so picture and sound keep the new stream's own lip-sync).
 * A forward gap under 10 s is left alone: it may be one track's missing data, which a shift would put out of sync.
 * Other tracks (subtitles) only follow. Live transport streams over plain HTTP only: HLS has its own handling.
 */
@OptIn(UnstableApi::class)
internal class TsJumpSmoother(private val inner: Extractor) : Extractor {
    /** The shift in use for new jumps (µs added to every sample time), and each track's own state. */
    private var shiftUs = 0L
    private val tracks = ArrayList<Track>()

    override fun sniff(input: ExtractorInput): Boolean = inner.sniff(input)
    override fun getSniffFailureDetails() = inner.sniffFailureDetails
    override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation
    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = inner.read(input, seekPosition)
    override fun release() = inner.release()

    override fun seek(position: Long, timeUs: Long) {
        shiftUs = 0L
        tracks.forEach { it.reset() }
        inner.seek(position, timeUs)
    }

    override fun init(output: ExtractorOutput) = inner.init(object : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput =
            Track(output.track(id, type), watched = type == C.TRACK_TYPE_VIDEO || type == C.TRACK_TYPE_AUDIO).also { tracks += it }
        override fun endTracks() = output.endTracks()
        override fun seekMap(seekMap: SeekMap) = output.seekMap(seekMap)
    })

    private inner class Track(private val out: TrackOutput, private val watched: Boolean) : TrackOutput by out {
        private var applied = 0L
        private var latestUs = C.TIME_UNSET

        fun reset() { applied = 0L; latestUs = C.TIME_UNSET }

        private fun inLine(timeUs: Long) = timeUs >= latestUs - BACK_US && timeUs <= latestUs + AHEAD_US

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            if (!watched) { out.sampleMetadata(timeUs + shiftUs, flags, size, offset, cryptoData); return }
            var t = timeUs + applied
            if (latestUs != C.TIME_UNSET && !inLine(t)) {
                // (The other track met the jump first: its shift, when that puts this one back in line.)
                if (shiftUs != applied && inLine(timeUs + shiftUs)) applied = shiftUs
                else {
                    shiftUs = latestUs + STEP_US - timeUs
                    Log.i("Playback", "stream jumped ${(t - latestUs) / 1000} ms in time: carried on")
                    applied = shiftUs
                }
                t = timeUs + applied
            }
            if (latestUs == C.TIME_UNSET || t > latestUs) latestUs = t
            out.sampleMetadata(t, flags, size, offset, cryptoData)
        }
    }

    /** The player's readers with the transport stream one wrapped. */
    class Factory(private val base: ExtractorsFactory) : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> = wrap(base.createExtractors())
        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> = wrap(base.createExtractors(uri, responseHeaders))
        @Deprecated("as the library's")
        override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
            @Suppress("DEPRECATION") base.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled); return this
        }
        override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
            base.setSubtitleParserFactory(subtitleParserFactory); return this
        }
        private fun wrap(list: Array<Extractor>): Array<Extractor> =
            Array(list.size) { i -> list[i].let { if (it is TsExtractor) TsJumpSmoother(it) else it } }
    }

    private companion object {
        /** Further back than the picture's own frame reordering ever goes. */
        const val BACK_US = 2_000_000L
        const val AHEAD_US = 10_000_000L
        /** Where the first sample after a jump lands, after the latest before it. */
        const val STEP_US = 40_000L
    }
}
