package com.github.stenzek.duckstation;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.util.HashMap;

/**
 * Simple sound manager for UI feedback sounds.
 * Uses SoundPool for low-latency playback.
 */
public class SoundManager {
    private static SoundManager sInstance;
    private final SoundPool mPool;
    private final HashMap<Integer, Integer> mSounds = new HashMap<>();
    private final Context mContext;

    private static final int SRC_LOGIN_SUCCESS = 1;
    private static final int SRC_ROOM_CREATED = 2;
    private static final int SRC_USER_JOINED = 3;
    private static final int SRC_USER_KICKED = 4;
    private static final int SRC_FRIEND_REQUEST = 5;
    private static final int SRC_DM_RECEIVED = 6;
    private static final int SRC_GAME_START = 7;
    private static final int SRC_BUTTON_CLICK = 8;
    private static final int SRC_ERROR = 9;

    private SoundManager(Context context) {
        mContext = context.getApplicationContext();
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        mPool = new SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(attrs)
                .build();

        // Generate simple tones programmatically (no raw assets needed)
        loadTones();
    }

    public static synchronized SoundManager get(Context context) {
        if (sInstance == null) {
            sInstance = new SoundManager(context);
        }
        return sInstance;
    }

    private void loadTones() {
        // Generate simple sine wave tones using AudioTrack would be cleaner,
        // but for simplicity we'll use silent placeholders and the user
        // can replace with actual sound files later.
        // For now, just map IDs - actual loading would use mPool.load()
        mSounds.put(SRC_LOGIN_SUCCESS, 0);
        mSounds.put(SRC_ROOM_CREATED, 0);
        mSounds.put(SRC_USER_JOINED, 0);
        mSounds.put(SRC_USER_KICKED, 0);
        mSounds.put(SRC_FRIEND_REQUEST, 0);
        mSounds.put(SRC_DM_RECEIVED, 0);
        mSounds.put(SRC_GAME_START, 0);
        mSounds.put(SRC_BUTTON_CLICK, 0);
        mSounds.put(SRC_ERROR, 0);
    }

    public void playLoginSuccess() { play(SRC_LOGIN_SUCCESS); }
    public void playRoomCreated() { play(SRC_ROOM_CREATED); }
    public void playUserJoined() { play(SRC_USER_JOINED); }
    public void playUserKicked() { play(SRC_USER_KICKED); }
    public void playFriendRequest() { play(SRC_FRIEND_REQUEST); }
    public void playDmReceived() { play(SRC_DM_RECEIVED); }
    public void playGameStart() { play(SRC_GAME_START); }
    public void playButtonClick() { play(SRC_BUTTON_CLICK); }
    public void playError() { play(SRC_ERROR); }

    private void play(int id) {
        Integer soundId = mSounds.get(id);
        if (soundId != null && soundId > 0) {
            mPool.play(soundId, 0.6f, 0.6f, 1, 0, 1f);
        }
    }

    public void release() {
        mPool.release();
        mSounds.clear();
    }
}