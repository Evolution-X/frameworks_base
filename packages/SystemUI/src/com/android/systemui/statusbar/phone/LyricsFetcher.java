/*
 * Copyright (C) 2024-2026 Lunaris AOSP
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

package com.android.systemui.statusbar.phone;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import com.android.systemui.axdynamicbar.data.source.lyrics.LyricsLanguage;
import com.android.systemui.axdynamicbar.data.source.lyrics.LyricsRepository;
import com.android.systemui.axdynamicbar.data.source.lyrics.LyricsTrack;
import com.android.systemui.axdynamicbar.model.LyricLine;

import kotlinx.coroutines.Job;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Follows the active media session and reports the current line of its lyrics, for the status
 * bar lyrics and Now Playing. The lyrics come from {@link LyricsRepository}, the lookup shared
 * with the Dynamic Bar and the Dynamic Island, so a song is only looked up once however many of
 * them show it.
 */
public class LyricsFetcher {

    private static final String TAG = "LyricsFetcher";

    private static final long POSITION_POLL_INTERVAL_MS = 1000L;
    private static final long RETRY_DELAY_MS = 15_000L;
    private static final int MAX_RETRIES = 2;
    private static final Object RETRY_TOKEN = new Object();

    private static volatile LyricsFetcher sInstance;

    public static synchronized LyricsFetcher getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new LyricsFetcher(context.getApplicationContext());
        }
        return sInstance;
    }

    public interface Callback {
        void onSyncedLineChanged(String prevLine, String currentLine, String nextLine);
        void onPlainLyricsAvailable(String plainLyrics);
        void onLyricsCleared();
    }

    private final Context mContext;
    private final MediaSessionManager mMediaSessionManager;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private final Set<Callback> mCallbacks = new CopyOnWriteArraySet<>();
    private boolean mStarted;

    private MediaController mActiveController;
    private final MediaController.Callback mControllerCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            dispatchPlaybackUpdate();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            maybeFetchForCurrentMetadata();
        }

        @Override
        public void onSessionDestroyed() {
            detachActiveController();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener mSessionsChangedListener =
            controllers -> attachBestController(controllers);

    private List<LyricLine> mCurrentLines = Collections.emptyList();
    private String mLastFetchedSong;
    private String mLastFetchedArtist;
    private String mLastPlainLyrics;
    private int mFetchGeneration = 0;
    private int mLastActiveIndex = -1;
    private boolean mPolling;
    private boolean mPlainLyricsDelivered;
    private int mRetryCount = 0;
    private Job mLookup;

    private final Runnable mPollRunnable = new Runnable() {
        @Override
        public void run() {
            dispatchPlaybackUpdate();
            if (mPolling) {
                mMainHandler.postDelayed(this, POSITION_POLL_INTERVAL_MS);
            }
        }
    };

    private LyricsFetcher(Context context) {
        mContext = context.getApplicationContext();
        mMediaSessionManager = mContext.getSystemService(MediaSessionManager.class);
    }

    public void addCallback(Callback callback) {
        mMainHandler.post(() -> {
            mCallbacks.add(callback);
            if (!mStarted) {
                mStarted = true;
                startInternal();
            } else {
                replayCurrentStateTo(callback);
            }
        });
    }


    public void removeCallback(Callback callback) {
        mMainHandler.post(() -> {
            mCallbacks.remove(callback);
            if (mCallbacks.isEmpty() && mStarted) {
                mStarted = false;
                stopInternal();
            }
        });
    }

    private void replayCurrentStateTo(Callback callback) {
        if (!mCurrentLines.isEmpty()) {
            if (mLastActiveIndex >= 0) {
                String prev = mLastActiveIndex > 0
                        ? mCurrentLines.get(mLastActiveIndex - 1).getText() : null;
                String current = mCurrentLines.get(mLastActiveIndex).getText();
                String next = mLastActiveIndex + 1 < mCurrentLines.size()
                        ? mCurrentLines.get(mLastActiveIndex + 1).getText() : null;
                callback.onSyncedLineChanged(prev, current, next);
            }
        } else if (mPlainLyricsDelivered && mLastPlainLyrics != null) {
            callback.onPlainLyricsAvailable(mLastPlainLyrics);
        }
    }

    private void startInternal() {
        if (mMediaSessionManager == null) return;
        ComponentName listenerComponent =
                new ComponentName(mContext, com.android.systemui.statusbar.NotificationListener.class);
        try {
            mMediaSessionManager.addOnActiveSessionsChangedListener(
                    mSessionsChangedListener, listenerComponent, mMainHandler);
            attachBestController(mMediaSessionManager.getActiveSessions(listenerComponent));
        } catch (SecurityException e) {
            Log.e(TAG, "Missing notification listener access", e);
        }
    }

    private void stopInternal() {
        if (mMediaSessionManager != null) {
            mMediaSessionManager.removeOnActiveSessionsChangedListener(mSessionsChangedListener);
        }
        detachActiveController();
    }

    private void attachBestController(List<MediaController> controllers) {
        MediaController best = null;
        if (controllers != null) {
            for (MediaController c : controllers) {
                PlaybackState state = c.getPlaybackState();
                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                    best = c;
                    break;
                }
                if (best == null && state != null) {
                    best = c;
                }
            }
        }

        if (best == null) {
            detachActiveController();
            return;
        }
        if (mActiveController != null
                && TextUtils.equals(mActiveController.getPackageName(), best.getPackageName())
                && mActiveController.getSessionToken().equals(best.getSessionToken())) {
            return;
        }

        detachActiveController();
        mActiveController = best;
        mActiveController.registerCallback(mControllerCallback, mMainHandler);
        maybeFetchForCurrentMetadata();
        dispatchPlaybackUpdate();
    }

    private void detachActiveController() {
        if (mActiveController != null) {
            mActiveController.unregisterCallback(mControllerCallback);
            mActiveController = null;
        }
        stopPolling();
        clearLyrics();
    }

    private void clearLyrics() {
        cancelLookup();
        // Drops a lookup whose result is already on its way.
        mFetchGeneration++;
        mCurrentLines = Collections.emptyList();
        mLastFetchedSong = null;
        mLastFetchedArtist = null;
        mLastPlainLyrics = null;
        mLastActiveIndex = -1;
        mPlainLyricsDelivered = false;
        mMainHandler.post(() -> {
            for (Callback cb : mCallbacks) cb.onLyricsCleared();
        });
    }

    private void maybeFetchForCurrentMetadata() {
        if (mActiveController == null) return;
        MediaMetadata metadata = mActiveController.getMetadata();
        if (metadata == null) {
            clearLyrics();
            return;
        }
        String song = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);

        if (TextUtils.isEmpty(song) || TextUtils.isEmpty(artist)) {
            clearLyrics();
            return;
        }
        if (TextUtils.equals(song, mLastFetchedSong) && TextUtils.equals(artist, mLastFetchedArtist)) {
            return; // already fetched / fetching this track
        }
        mLastFetchedSong = song;
        mLastFetchedArtist = artist;
        mCurrentLines = Collections.emptyList();
        mLastActiveIndex = -1;
        mPlainLyricsDelivered = false;
        mRetryCount = 0;

        final int generation = ++mFetchGeneration;
        final LyricsTrack track = new LyricsTrack(mActiveController.getPackageName(), song, artist,
                metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));
        fetchLyrics(track, generation);
    }

    private void cancelLookup() {
        if (mLookup != null) {
            mLookup.cancel((CancellationException) null);
            mLookup = null;
        }
        mMainHandler.removeCallbacksAndMessages(RETRY_TOKEN);
    }

    private void fetchLyrics(LyricsTrack track, int generation) {
        cancelLookup();
        mLookup = LyricsRepository.lookUpAsync(track, LyricsRepository.servers(mContext),
                lookup -> mMainHandler.post(() -> onLookup(track, generation, lookup)));
    }

    private void onLookup(LyricsTrack track, int generation, LyricsRepository.Lookup lookup) {
        if (generation != mFetchGeneration) return;
        mLookup = null;
        LyricsRepository.Lyrics lyrics = lookup.getLyrics();
        List<LyricLine> lines = lyrics != null && lyrics.getLines() != null
                ? LyricsLanguage.INSTANCE.withoutExtras(lyrics.getLines())
                : Collections.emptyList();
        String plain = lyrics != null ? lyrics.getPlain() : null;
        mCurrentLines = lines;

        if (!mCurrentLines.isEmpty()) {
            startPolling();
            dispatchPlaybackUpdate();
        } else if (!TextUtils.isEmpty(plain)) {
            stopPolling();
            mPlainLyricsDelivered = true;
            mLastPlainLyrics = plain;
            for (Callback cb : mCallbacks) cb.onPlainLyricsAvailable(plain);
        } else if (!lookup.getConclusive() && mRetryCount < MAX_RETRIES) {
            // The lookup failed, such as without a connection, so it is tried again later.
            mRetryCount++;
            mMainHandler.postAtTime(() -> {
                if (generation == mFetchGeneration) fetchLyrics(track, generation);
            }, RETRY_TOKEN, SystemClock.uptimeMillis() + RETRY_DELAY_MS);
        } else {
            stopPolling();
            for (Callback cb : mCallbacks) cb.onLyricsCleared();
        }
    }

    private void startPolling() {
        if (mPolling) return;
        mPolling = true;
        mMainHandler.post(mPollRunnable);
    }

    private void stopPolling() {
        mPolling = false;
        mMainHandler.removeCallbacks(mPollRunnable);
    }

    private void dispatchPlaybackUpdate() {
        if (mActiveController == null || mCurrentLines.isEmpty()) return;
        PlaybackState state = mActiveController.getPlaybackState();
        if (state == null) return;

        int playbackState = state.getState();
        boolean isPlaying = playbackState == PlaybackState.STATE_PLAYING;
        boolean isStoppedOrIdle = playbackState == PlaybackState.STATE_STOPPED
                || playbackState == PlaybackState.STATE_NONE
                || playbackState == PlaybackState.STATE_ERROR;

        if (!isPlaying) {
            if (mLastActiveIndex != -1) {
                mLastActiveIndex = -1;
                for (Callback cb : mCallbacks) cb.onSyncedLineChanged(null, null, null);
            }
            if (isStoppedOrIdle) {
                stopPolling();
            }
            return;
        }

        if (!mPolling) {
            startPolling();
        }

        long positionMs = state.getPosition();
        long elapsed = SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime();
        positionMs += (long) (elapsed * state.getPlaybackSpeed());
        positionMs = Math.max(0, positionMs);

        int activeIndex = activeLineIndex(mCurrentLines, positionMs);

        if (activeIndex != mLastActiveIndex) {
            mLastActiveIndex = activeIndex;
            String prev = activeIndex > 0
                    ? mCurrentLines.get(activeIndex - 1).getText() : null;
            String current = activeIndex >= 0
                    ? mCurrentLines.get(activeIndex).getText() : null;
            String next = activeIndex >= 0 && activeIndex + 1 < mCurrentLines.size()
                    ? mCurrentLines.get(activeIndex + 1).getText() : null;
            String prevOut = TextUtils.isEmpty(prev) ? null : prev;
            String currentOut = TextUtils.isEmpty(current) ? null : current;
            String nextOut = TextUtils.isEmpty(next) ? null : next;
            for (Callback cb : mCallbacks) {
                cb.onSyncedLineChanged(prevOut, currentOut, nextOut);
            }
        }
    }

    /** The last line that has started, or -1 before the first; the lines are sorted by time. */
    private static int activeLineIndex(List<LyricLine> lines, long positionMs) {
        int low = 0;
        int high = lines.size() - 1;
        int index = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (lines.get(mid).getTimeMs() <= positionMs) {
                index = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return index;
    }
}
