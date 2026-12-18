/*
 * Copyright (C) 2020 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.screenrecord;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.os.SystemClock;
import android.util.MathUtils;
import android.util.Slog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Recording internal audio
 */
public class ScreenInternalAudioRecorder {
    private static final long MICROSECONDS_IN_SECOND = 1000000L;
    private static String TAG = "ScreenAudioRecorder";
    private static final int CODEC_POLL_US = 10_000;
    private static final int CODEC_TIMEOUT_MS = 1_000;
    private static final float MIC_VOLUME_SCALE = 1.4f;
    private AudioRecord mAudioRecord;
    private AudioRecord mAudioRecordMic;
    private Config mConfig = new Config();
    private Thread mThread;
    private MediaProjection mMediaProjection;

    private boolean mInternal;
    private boolean mMic;
    private volatile boolean mStarted;

    private final List<AacTrack> mTracks = new ArrayList<>();

    private final ScreenRecordAudioHelper mAudioHelper;

    public ScreenInternalAudioRecorder(
            String outFile,
            MediaProjection mp,
            boolean includeInternalInput,
            boolean includeMicInput,
            ScreenRecordAudioHelper audioHelper
    ) throws IOException {
        this(outFile, null, mp, includeInternalInput, includeMicInput, audioHelper);
    }

    public ScreenInternalAudioRecorder(String outFile,
            String outFileMic,
            MediaProjection mp,
            boolean includeInternalInput,
            boolean includeMicInput,
            ScreenRecordAudioHelper audioHelper
    ) throws IOException {
        mInternal = includeInternalInput;
        mMic = includeMicInput;
        mMediaProjection = mp;
        mAudioHelper = audioHelper;
        Slog.d(TAG, "creating audio file " + outFile + ", mic file " + outFileMic);
        setupSimple(outFile, outFileMic);
    }
    /**
     * Audio recoding configuration
     */
    public static class Config {
        public int channelOutMask = AudioFormat.CHANNEL_OUT_MONO;
        public int channelInMask = AudioFormat.CHANNEL_IN_MONO;
        public int encoding = AudioFormat.ENCODING_PCM_16BIT;
        public int sampleRate = 44100;
        public int bitRate = 196000;
        public int bufferSizeBytes = 1 << 17;
        public boolean privileged = true;
        public boolean legacy_app_looback = false;

        @Override
        public String toString() {
            return  "channelMask=" + channelOutMask
                    + "\n   encoding=" + encoding
                    + "\n sampleRate=" + sampleRate
                    + "\n bufferSize=" + bufferSizeBytes
                    + "\n privileged=" + privileged
                    + "\n legacy app looback=" + legacy_app_looback;
        }

    }

    private void setupSimple(String outFile, String outFileMic) throws IOException {
        int size = AudioRecord.getMinBufferSize(
                mConfig.sampleRate, mConfig.channelInMask,
                mConfig.encoding) * 2;

        Slog.d(TAG, "audio buffer size: " + size);

        if (mInternal) {
            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(mConfig.encoding)
                    .setSampleRate(mConfig.sampleRate)
                    .setChannelMask(mConfig.channelOutMask)
                    .build();

            AudioPlaybackCaptureConfiguration playbackConfig =
                    new AudioPlaybackCaptureConfiguration.Builder(mMediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .build();

            mAudioRecord = new AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setAudioPlaybackCaptureConfig(playbackConfig)
                    .build();
        }

        if (mMic) {
            mAudioRecordMic = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    mConfig.sampleRate, AudioFormat.CHANNEL_IN_MONO, mConfig.encoding, size);
        }

        mTracks.add(new AacTrack(outFile, true));
        if (mMic && outFileMic != null) {
            mTracks.add(new AacTrack(outFileMic, false));
        }

        mThread = new Thread(this::record, TAG);
    }

    private void record() {
        int frames = Integer.MAX_VALUE;
        if (mInternal) {
            frames = mAudioRecord.getBufferSizeInFrames();
        }
        if (mMic) {
            frames = Math.min(frames, mAudioRecordMic.getBufferSizeInFrames());
        }
        int chunk = Math.max(1, frames / 2);
        if (mInternal && mMic ? recordMixed(chunk) : recordSingle(chunk)) {
            mTracks.forEach(AacTrack::endStream);
        }
    }

    private boolean recordSingle(int chunk) {
        short[] internal = new short[chunk];
        short[] mic = new short[chunk];
        AudioRecord input = mInternal ? mAudioRecord : mAudioRecordMic;
        short[] samples = mInternal ? internal : mic;
        while (mStarted) {
            int count = input.read(samples, 0, chunk);
            if (count < 0) {
                if (mStarted) {
                    Slog.e(TAG, "Audio read error: " + count);
                }
                break;
            }
            if (!encode(internal, mic, count)) {
                return false;
            }
        }
        return true;
    }

    private boolean recordMixed(int chunk) {
        // Keep one chunk of skew while leaving room for the next read from either source.
        short[] internal = new short[2 * chunk];
        short[] mic = new short[2 * chunk];
        long idleMs = Math.max(1, chunk * 1000L / (4 * mConfig.sampleRate));
        int pendingInternal = 0;
        int pendingMic = 0;
        while (mStarted) {
            int in = mAudioRecord.read(internal, pendingInternal, chunk,
                    AudioRecord.READ_NON_BLOCKING);
            int voice = mAudioRecordMic.read(mic, pendingMic, chunk, AudioRecord.READ_NON_BLOCKING);
            if (in < 0 && voice < 0) {
                if (mStarted) {
                    Slog.e(TAG, "Audio read errors: " + in + ", " + voice);
                }
                break;
            }
            if (in <= 0 && voice <= 0) {
                SystemClock.sleep(idleMs);
                continue;
            }

            int internalCount = pendingInternal + Math.max(in, 0);
            int micCount = pendingMic + Math.max(voice, 0);
            int available = Math.max(internalCount, micCount);
            int paired = Math.min(internalCount, micCount);
            // Do not let a stalled input block the other recorder indefinitely.
            int mixed = in < 0 || voice < 0
                    ? Math.min(available, chunk) : Math.max(paired, available - chunk);
            if (mixed > internalCount) {
                Arrays.fill(internal, internalCount, mixed, (short) 0);
                internalCount = mixed;
            }
            if (mixed > micCount) {
                Arrays.fill(mic, micCount, mixed, (short) 0);
                micCount = mixed;
            }
            if (!encode(internal, mic, mixed)) {
                return false;
            }
            pendingInternal = internalCount - mixed;
            pendingMic = micCount - mixed;
            System.arraycopy(internal, mixed, internal, 0, pendingInternal);
            System.arraycopy(mic, mixed, mic, 0, pendingMic);
        }
        int tail = Math.max(pendingInternal, pendingMic);
        Arrays.fill(internal, pendingInternal, tail, (short) 0);
        Arrays.fill(mic, pendingMic, tail, (short) 0);
        return encode(internal, mic, tail);
    }

    private boolean encode(short[] internal, short[] mic, int count) {
        for (AacTrack track : mTracks) {
            if (!track.encode(internal, mic, count)) {
                return false;
            }
        }
        return true;
    }

    /** An AAC stream in a file of its own: the mix, or the microphone alone at its own level. */
    private class AacTrack {
        private final boolean mIsMix;
        private final MediaMuxer mMuxer;
        private final MediaCodec mCodec;
        private int mTrackId = -1;
        private long mTotalBytes;

        AacTrack(String outFile, boolean isMix) throws IOException {
            mIsMix = isMix;
            mMuxer = new MediaMuxer(outFile, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            mCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            MediaFormat medFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, mConfig.sampleRate, 1);
            medFormat.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            medFormat.setInteger(MediaFormat.KEY_BIT_RATE, mConfig.bitRate);
            medFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, mConfig.encoding);
            medFormat.setInteger(MediaFormat.KEY_IS_DEFAULT, mIsMix ? 1 : 0);
            mCodec.configure(medFormat,
                    null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        }

        boolean encode(short[] internal, short[] mic, int count) {
            byte[] buffer = new byte[count * Short.BYTES];
            for (int i = 0; i < count; i++) {
                int sample = mic[i];
                if (mIsMix) {
                    int voice = MathUtils.constrain((int) (sample * MIC_VOLUME_SCALE),
                            Short.MIN_VALUE, Short.MAX_VALUE);
                    sample = MathUtils.constrain(internal[i] + voice,
                            Short.MIN_VALUE, Short.MAX_VALUE);
                }
                buffer[i * 2] = (byte) sample;
                buffer[i * 2 + 1] = (byte) (sample >> 8);
            }

            int offset = 0;
            while (offset < buffer.length) {
                int index = acquireInputBuffer();
                if (index < 0) {
                    return false;
                }
                ByteBuffer input = mCodec.getInputBuffer(index);
                input.clear();
                int size = Math.min(buffer.length - offset, input.remaining());
                input.put(buffer, offset, size);
                mCodec.queueInputBuffer(index, 0, size, presentationTimeUs(), 0);
                offset += size;
                mTotalBytes += size;
                writeOutput(false);
            }
            return true;
        }

        private long presentationTimeUs() {
            return MICROSECONDS_IN_SECOND * (mTotalBytes / Short.BYTES) / mConfig.sampleRate;
        }

        private int acquireInputBuffer() {
            long deadline = SystemClock.elapsedRealtime() + CODEC_TIMEOUT_MS;
            do {
                int index = mCodec.dequeueInputBuffer(CODEC_POLL_US);
                if (index >= 0) {
                    return index;
                }
                writeOutput(false);
            } while (SystemClock.elapsedRealtime() < deadline);
            Slog.e(TAG, "Timed out waiting for an AAC input buffer");
            return MediaCodec.INFO_TRY_AGAIN_LATER;
        }

        void endStream() {
            int index = acquireInputBuffer();
            if (index >= 0) {
                mCodec.queueInputBuffer(index, 0, 0, presentationTimeUs(),
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                writeOutput(true);
            }
        }

        private void writeOutput(boolean waitForEos) {
            long deadline = SystemClock.elapsedRealtime() + CODEC_TIMEOUT_MS;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            do {
                int index = mCodec.dequeueOutputBuffer(info, waitForEos ? CODEC_POLL_US : 0);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat newFormat = mCodec.getOutputFormat();
                    newFormat.setInteger(MediaFormat.KEY_IS_DEFAULT, mIsMix ? 1 : 0);
                    mTrackId = mMuxer.addTrack(newFormat);
                    mMuxer.start();
                } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!waitForEos) {
                        return;
                    }
                } else if (index >= 0) {
                    if (mTrackId >= 0 && info.size > 0
                            && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        mMuxer.writeSampleData(mTrackId, mCodec.getOutputBuffer(index), info);
                    }
                    mCodec.releaseOutputBuffer(index, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        return;
                    }
                }
            } while (SystemClock.elapsedRealtime() < deadline);
            Slog.e(TAG, "Timed out draining AAC output");
        }

        void start() {
            mCodec.start();
        }

        void stop() {
            mCodec.stop();
            if (mTrackId >= 0) {
                mMuxer.stop();
            }
        }

        void release() {
            mCodec.release();
            mMuxer.release();
        }
    }

    /**
    * start recording
     * @throws IllegalStateException if recording fails to initialize
    */
    public synchronized void start() throws IllegalStateException {
        if (mThread == null) {
            throw new IllegalStateException("Recording stopped and can't restart (single use)");
        }
        if (mStarted) {
            throw new IllegalStateException("Recording already started");
        }
        try {
            mTracks.forEach(AacTrack::start);
            if (mMic) {
                // Setup BT SCO before starting internal audio capture to avoid routing
                // transition glitches.
                mAudioHelper.setupBtScoIfNeeded();
            }
            if (mInternal) {
                startInput(mAudioRecord);
            }
            if (mMic) {
                startInput(mAudioRecordMic);
            }
            mStarted = true;
            mThread.start();
        } catch (RuntimeException e) {
            mStarted = false;
            release();
            throw e;
        }
    }

    private static void startInput(AudioRecord input) {
        input.startRecording();
        if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            throw new IllegalStateException("Audio recording failed to start");
        }
    }

    /**
     * end recording
     */
    public synchronized void end() {
        if (!mStarted) {
            return;
        }
        mStarted = false;
        try {
            stopInputs();
        } finally {
            finishRecording();
        }
    }

    private void stopInputs() {
        if (!mInternal || !mMic) {
            (mInternal ? mAudioRecord : mAudioRecordMic).stop();
            return;
        }
        // Either stop can outlast the other input's buffer once the reader exits.
        CompletableFuture<Void> micStop = CompletableFuture.runAsync(mAudioRecordMic::stop,
                task -> new Thread(task, "ScreenMicStop").start());
        try {
            mAudioRecord.stop();
        } finally {
            micStop.join();
        }
    }

    private void finishRecording() {
        boolean interrupted = false;
        while (mThread.isAlive()) {
            try {
                mThread.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        try {
            mTracks.forEach(AacTrack::stop);
        } finally {
            release();
        }
    }

    private void release() {
        mThread = null;
        if (mInternal) {
            mAudioRecord.release();
        }
        if (mMic) {
            mAudioRecordMic.release();
        }
        mAudioHelper.clearBtScoIfNeeded();
        mTracks.forEach(AacTrack::release);
    }
}
