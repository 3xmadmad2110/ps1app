package com.github.stenzek.duckstation;

import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Vibrator;
import android.util.Log;
import android.view.Display;
import android.view.PixelCopy;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

/**
 * An example full-screen activity that shows and hides the system UI (i.e.
 * status bar and navigation/system bar) with user interaction.
 */
public class EmulationActivity extends AppCompatActivity implements SurfaceHolder.Callback {
    /**
     * Settings interfaces.
     */
    private SharedPreferences mPreferences;
    private boolean mWasDestroyed = false;
    private boolean mStopRequested = false;
    private boolean mApplySettingsOnSurfaceRestored = false;
    private String mGamePath = null;
    private String mGameCode = null;
    private String mGameTitle = null;
    private String mGameCoverPath = null;
    private EmulationSurfaceView mContentView;
    private MenuDialogFragment mPauseMenu;

    private boolean getBooleanSetting(String key, boolean defaultValue) {
        return mPreferences.getBoolean(key, defaultValue);
    }

    private void setBooleanSetting(String key, boolean value) {
        SharedPreferences.Editor editor = mPreferences.edit();
        editor.putBoolean(key, value);
        editor.apply();
    }

    private String getStringSetting(String key, String defaultValue) {
        return mPreferences.getString(key, defaultValue);
    }

    private int getIntSetting(String key, int defaultValue) {
        try {
            return mPreferences.getInt(key, defaultValue);
        } catch (ClassCastException e) {
            try {
                final String stringValue = mPreferences.getString(key, Integer.toString(defaultValue));
                return Integer.parseInt(stringValue);
            } catch (Exception e2) {
                return defaultValue;
            }
        }
    }

    private void setStringSetting(String key, String value) {
        SharedPreferences.Editor editor = mPreferences.edit();
        editor.putString(key, value);
        editor.apply();
    }

    private android.widget.TextView gameNotice;
    private final Runnable hideNotice = () -> {
        if (gameNotice != null) gameNotice.setVisibility(android.view.View.GONE);
    };

    // Called from the core. Android handles Persian shaping and mixed RTL/numeric text.
    public void showGameNotice(String message, float seconds) {
        if (message == null || message.trim().isEmpty()) return;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (gameNotice == null) {
                android.widget.FrameLayout root = findViewById(android.R.id.content);
                if (root == null) return;
                float density = getResources().getDisplayMetrics().density;
                int pad = Math.round(8 * density);
                gameNotice = new android.widget.TextView(this);
                gameNotice.setTypeface(NetplayUiKit.font(this, "Medium"));
                gameNotice.setTextSize(13);
                gameNotice.setTextColor(0xFFFFFFFF);
                gameNotice.setTextDirection(android.view.View.TEXT_DIRECTION_FIRST_STRONG_RTL);
                gameNotice.setGravity(android.view.Gravity.CENTER);
                gameNotice.setPadding(pad*2, pad, pad*2, pad);
                gameNotice.setMaxLines(3);
                gameNotice.setEllipsize(android.text.TextUtils.TruncateAt.END);
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setColor(0xDD101828);
                bg.setCornerRadius(pad*1.5f);
                gameNotice.setBackground(bg);
                android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    -2, -2, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
                lp.topMargin = pad * 2;
                lp.leftMargin = lp.rightMargin = Math.min(pad * 14, getResources().getDisplayMetrics().widthPixels / 4);
                root.addView(gameNotice, lp);
            }
            gameNotice.removeCallbacks(hideNotice);
            gameNotice.setText(message);
            gameNotice.setVisibility(android.view.View.VISIBLE);
            gameNotice.bringToFront();
            gameNotice.postDelayed(hideNotice, Math.max(1400, Math.min(4200, (int)(seconds * 1000))));
        });
    }

    private void reportErrorOnUIThread(String message) {
        // Toast.makeText(this, message, Toast.LENGTH_LONG);
        new AlertDialog.Builder(this)
                .setTitle(R.string.emulation_activity_error)
                .setMessage(message)
                .setPositiveButton(R.string.emulation_activity_ok, (dialog, button) -> {
                    dialog.dismiss();
                    enableFullscreenImmersive();
                })
                .create()
                .show();
    }

    public void reportError(String message) {
        Log.e("EmulationActivity", message);

        Object lock = new Object();
        runOnUiThread(() -> {
            // Toast.makeText(this, message, Toast.LENGTH_LONG);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.emulation_activity_error)
                    .setMessage(message)
                    .setPositiveButton(R.string.emulation_activity_ok, (dialog, button) -> {
                        dialog.dismiss();
                        enableFullscreenImmersive();
                        synchronized (lock) {
                            lock.notify();
                        }
                    })
                    .create()
                    .show();
        });

        synchronized (lock) {
            try {
                lock.wait();
            } catch (InterruptedException e) {
            }
        }
    }

    private EmulationThread mEmulationThread;

    private void stopEmulationThread() {
        if (mEmulationThread == null)
            return;

        mEmulationThread.stopAndJoin();
        mEmulationThread = null;
    }

    // PS1App: true only when the game was launched through the multiplayer
    // button — plain "play" runs fully offline with no netplay UI at all.
    private boolean mNetplaySession = false;
    private NetplayAutoStart.Pending mNetplayPending;

    public boolean isNetplaySession() {
        return mNetplaySession;
    }

    public void onEmulationStarted() {
        runOnUiThread(() -> {
            updateRequestedOrientation();
            updateOrientation();
        });
        maybeAutoStartNetplay();
    }

    /**
     * Consumes a pre-game lobby decision (NetplayAutoStart) once emulation is
     * running: the host starts the GGPO session, the guest joins it. Both are
     * retried for a while, since the other side may still be booting.
     */
    public boolean isOnlineGame() { return mOnlineGame; }

    private NetplayHudView pingHud;
    private NetplayChatHud roomHud;
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode==RoomVoice.REQUEST) RoomVoice.permissionResult(this);
    }

    private volatile boolean mOnlineGame;
    private volatile boolean mStopNetplayStart;

    // A disconnected device must return to the existing seat, not keep
    // playing an offline copy after the other device has taken over.
    private void watchOnlineSession() {
        if (mStopNetplayStart || isDestroyed() || isFinishing() || !mOnlineGame) return;
        NetplayOnlineClient c = NetplayOnlineClient.get(this);
        org.json.JSONObject room = c.currentRoomState();
        if (room == null || !room.optBoolean("started")) {
            mOnlineGame = false;
            finish();
            return;
        }
        if (c.recoveringGame()) {
            getWindow().getDecorView().postDelayed(this::watchOnlineSession, 1000);
            return;
        }
        org.json.JSONArray ms = room.optJSONArray("members");
        if (ms != null) {
            for (int i = 0; i < ms.length(); ++i) {
                org.json.JSONObject m = ms.optJSONObject(i);
                if (m != null && c.savedUsername().equals(m.optString("username")) && m.optBoolean("rejoin")) {
                    mOnlineGame = false; // already flagged by the server
                    finish();
                    return;
                }
            }
        }
        AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi == null || !hi.netplayIsActive()) {
            finish();
            return;
        }
        if (hi.netplayLiveHost()) c.seatMessage("live", "", false);
        getWindow().getDecorView().postDelayed(this::watchOnlineSession, 1000);
    }

    private void maybeAutoStartNetplay() {
        final NetplayAutoStart.Pending pending = mNetplayPending;
        mNetplayPending = null;
        if (pending == null)
            return;
        mOnlineGame = pending.relayAddr != null && pending.relayPort > 0;
        final AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi == null) {
            // keep the request alive so a later emulation start can consume it
            NetplayAutoStart.set(pending);
            return;
        }
        if (mOnlineGame) runOnUiThread(() -> android.widget.Toast.makeText(this,
                pending.host ? "آماده‌سازی اتاق و اتصال به سرور…" : "در حال ورود به بازی و اتصال به میزبان…",
                android.widget.Toast.LENGTH_SHORT).show());
        new Thread(() -> {
            try {
                Thread.sleep(5000); // give the game time to boot past early init
            } catch (InterruptedException e) {
                return;
            }
            NetplayAutoStart.setRoleLabel(pending.host ? "میزبان" : (pending.spectator ? "تماشاگر" : "مهمان"));
            boolean ok = false;
            for (int attempt = 0; attempt < 10 && !ok; attempt++) {
                if (mStopNetplayStart || isFinishing() || isDestroyed()) return;
                if (mOnlineGame)
                    {
                    hi.netplaySetRelayTarget(pending.relayAddr, pending.relayPort);
                    NetplayOnlineClient lobby=NetplayOnlineClient.get(this);
                    hi.netplayConfigure(pending.relayPort,lobby.gameCapacity,lobby.meshKey,0);
                }
                if (pending.host) {
                    ok = hi.netplayHostSession(pending.nickname, pending.port, pending.password,
                            pending.inputDelay);
                } else {
                    ok = hi.netplayJoinSession(pending.nickname, pending.address, pending.port,
                            pending.password, pending.inputDelay, pending.spectator);
                }
                if (ok && mOnlineGame && !mStopNetplayStart) {
                    runOnUiThread(() -> {
                        if (mStopNetplayStart) return;
                        NetplayOnlineClient c = NetplayOnlineClient.get(this);
                        c.publishGameRoster(c.currentRoomState());
                        c.voice.applyGameLevel();
                    });
                }
                if (!ok) {
                    try {
                        Thread.sleep(2500);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
            if (mOnlineGame && !mStopNetplayStart) {
                if (ok) runOnUiThread(this::watchOnlineSession);
                else runOnUiThread(this::finish);
            }
        }, "NetplayAutoStart").start();
    }

    public void onEmulationStopped() {
        runOnUiThread(() -> {
            if (!mWasDestroyed && !mStopRequested)
                finish();
        });
    }

    public void onRunningGameChanged(String path, String code, String title, String coverPath) {
        runOnUiThread(() -> {
            mGamePath = path;
            mGameTitle = title;
            mGameCode = code;
            mGameCoverPath = coverPath;
        });
    }

    public float getRefreshRate() {
        WindowManager windowManager = getWindowManager();
        if (windowManager == null) {
            windowManager = ((WindowManager) getSystemService(Context.WINDOW_SERVICE));
            if (windowManager == null)
                return -1.0f;
        }

        Display display = windowManager.getDefaultDisplay();
        if (display == null)
            return -1.0f;

        return display.getRefreshRate();
    }

    public void openPauseMenu() {
        runOnUiThread(() -> {
            showPauseMenu();
        });
    }

    public String[] getInputDeviceNames() {
        return (mContentView != null) ? mContentView.getInputDeviceNames() : null;
    }

    public boolean hasInputDeviceVibration(int controllerIndex) {
        return (mContentView != null) ? mContentView.hasInputDeviceVibration(controllerIndex) : null;
    }

    public void setInputDeviceVibration(int controllerIndex, float smallMotor, float largeMotor) {
        if (mContentView != null)
            mContentView.setInputDeviceVibration(controllerIndex, smallMotor, largeMotor);
    }

    private void doApplySettings() {
        AndroidHostInterface.getInstance().applySettings();
        updateRequestedOrientation();
        updateControllers();
        updateSustainedPerformanceMode();
        updateDisplayInCutout();
    }

    private void applySettings() {
        if (!AndroidHostInterface.getInstance().isEmulationThreadRunning())
            return;

        if (AndroidHostInterface.getInstance().hasSurface()) {
            doApplySettings();
        } else {
            mApplySettingsOnSurfaceRestored = true;
        }
    }

    /// Ends the activity if it was restored without properly being created.
    private boolean checkActivityIsValid() {
        if (!AndroidHostInterface.hasInstance() || !AndroidHostInterface.getInstance().isEmulationThreadRunning()) {
            finish();
            return false;
        }

        return true;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // Once we get a surface, we can boot.
        AndroidHostInterface.getInstance().surfaceChanged(holder.getSurface(), format, width, height);

        if (mEmulationThread != null) {
            updateOrientation();

            if (mApplySettingsOnSurfaceRestored) {
                mApplySettingsOnSurfaceRestored = false;
                doApplySettings();
            }

            return;
        }

        final String bootPath = getIntent().getStringExtra("bootPath");
        final boolean saveStateOnExit = getBooleanSetting("Main/SaveStateOnExit", true);
        final boolean resumeState = getIntent().getBooleanExtra("resumeState", saveStateOnExit);
        final String bootSaveStatePath = getIntent().getStringExtra("saveStatePath");

        mEmulationThread = EmulationThread.create(this, bootPath, resumeState, bootSaveStatePath);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        Log.i("EmulationActivity", "Surface destroyed");

        if (mPauseMenu != null)
            mPauseMenu.close(false);

        // Save the resume state in case we never get back again...
        if (AndroidHostInterface.getInstance().isEmulationThreadRunning() && !mStopRequested)
            AndroidHostInterface.getInstance().saveResumeState(true);

        AndroidHostInterface.getInstance().surfaceChanged(null, 0, 0, 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        mPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        super.onCreate(savedInstanceState);

        Log.i("EmulationActivity", "OnCreate");

        // we might be coming from a third-party launcher if the host interface isn't setup
        if (!AndroidHostInterface.hasInstance() && !AndroidHostInterface.createInstance(this)) {
            finish();
            return;
        }

        enableFullscreenImmersive();
        setContentView(R.layout.activity_emulation);

        mContentView = findViewById(R.id.fullscreen_content);
        mContentView.getHolder().addCallback(this);
        mContentView.setFocusableInTouchMode(true);
        mContentView.setFocusable(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mContentView.setFocusedByDefault(true);
        }
        mContentView.requestFocus();

        // Sort out rotation.
        updateOrientation();
        updateSustainedPerformanceMode();
        updateDisplayInCutout();

        // Determine the online layout before constructing the touch controls.
        mNetplayPending = NetplayAutoStart.consume();
        mNetplaySession = (mNetplayPending != null);
        updateControllers();
        registerInputDeviceListener();

        if (mNetplaySession) try {
            final android.widget.FrameLayout hudRoot = (android.widget.FrameLayout) findViewById(android.R.id.content);
            final NetplayHudView hud = new NetplayHudView(this);
            pingHud = hud;
            hud.setZ(1000f); // above the touchscreen controller overlay
            final android.widget.FrameLayout.LayoutParams hudParams =
                    new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.Gravity.TOP | android.view.Gravity.START);
            final float density = getResources().getDisplayMetrics().density;
            hudParams.topMargin = (int) (12 * density + 0.5f);
            hudParams.leftMargin = (int) (12 * density + 0.5f);
            hud.setLayoutParams(hudParams);
            hudRoot.addView(hud);

            // In-game room chat & presence: COD-style roster + fixed 💬 chat
            // button under the ping HUD (the HUD's second tap just collapses it)
            final NetplayChatHud chatHud = new NetplayChatHud(this);
            hudRoot.addView(chatHud, new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
            roomHud = chatHud;
            NetplayOnlineClient.setChatHook(chatHud);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        enableFullscreenImmersive();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        enableFullscreenImmersive();
    }

    @Override
    protected void onDestroy() {
        mStopNetplayStart = true;
        if(exitPrompt!=null)exitPrompt.dismiss();
        if (mOnlineGame && !isChangingConfigurations())
            NetplayOnlineClient.get(this).exitGame();
        super.onDestroy();
        Log.i("EmulationActivity", "OnStop");
        if (mEmulationThread != null) {
            mWasDestroyed = true;
            stopEmulationThread();
        }
        // stop feeding chat/ping into a dead activity
        if(roomHud!=null)NetplayOnlineClient.get(this).voice.closeMixer(this);
        NetplayOnlineClient.clearChatHook(roomHud);

        unregisterInputDeviceListener();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (!checkActivityIsValid()) {
            // we must've got killed off in the background :(
            return;
        }

        if (requestCode == REQUEST_CODE_SETTINGS) {
            if (AndroidHostInterface.getInstance().isEmulationThreadRunning()) {
                applySettings();
            }
        } else if (requestCode == REQUEST_IMPORT_PATCH_CODES) {
            if (data == null || data.getData() == null)
                return;

            importPatchesFromFile(data.getData());
        } else if (requestCode == REQUEST_CHANGE_DISC_FILE) {
            if (data == null || data.getData() == null)
                return;

            AndroidHostInterface.getInstance().setMediaFilename(data.getDataString());
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (pingHud != null && event.getActionMasked() == MotionEvent.ACTION_DOWN)
            pingHud.outsideDown(event);
        return super.dispatchTouchEvent(event);
    }

    private AlertDialog exitPrompt;

    @Override
    public void onBackPressed() {
        if (pingHud != null && pingHud.collapse()) return;
        if (roomHud != null && roomHud.closePanel()) return;
        if (isFinishing() || isDestroyed() || exitPrompt!=null) return;
        exitPrompt=new AlertDialog.Builder(this)
                .setMessage("آیا از بازی خارج می‌شوید؟")
                .setNegativeButton("خیر، ادامه بازی",null)
                .setPositiveButton("بله، خروج",(dialog,which)->{
                    mStopRequested=true;
                    finish();
                }).create();
        exitPrompt.setOnDismissListener(d->{
            exitPrompt=null;
            if(!isFinishing() && !isDestroyed())enableFullscreenImmersive();
        });
        exitPrompt.show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if(mOnlineGame && NetplayOnlineClient.get(this).voice.volumeKey(this,event,true))return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (mContentView.onKeyDown(event.getKeyCode(), event))
                return true;
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            if (mContentView.onKeyUp(event.getKeyCode(), event))
                return true;
        }

        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if (mContentView.onGenericMotionEvent(ev))
            return true;

        return super.dispatchGenericMotionEvent(ev);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        if (checkActivityIsValid())
            updateOrientation(newConfig.orientation);
    }

    private void updateRequestedOrientation() {
        final String orientation = getStringSetting("Main/EmulationScreenOrientation", "unspecified");
        if (orientation.equals("portrait"))
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
        else if (orientation.equals("landscape"))
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
        else if (orientation.equals("sensor"))
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        else
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    private void updateOrientation() {
        final int orientation = getResources().getConfiguration().orientation;
        updateOrientation(orientation);
    }

    private void updateOrientation(int newOrientation) {
        if (newOrientation == Configuration.ORIENTATION_PORTRAIT)
            AndroidHostInterface.getInstance().setDisplayAlignment(AndroidHostInterface.DISPLAY_ALIGNMENT_TOP_OR_LEFT);
        else
            AndroidHostInterface.getInstance().setDisplayAlignment(AndroidHostInterface.DISPLAY_ALIGNMENT_CENTER);

        if (mTouchscreenController != null)
            mTouchscreenController.updateOrientation();
    }

    private void enableFullscreenImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if (mContentView != null)
            mContentView.requestFocus();
    }

    private void updateDisplayInCutout() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P)
            return;

        final boolean shouldExpand = getBooleanSetting("Display/ExpandToCutout", false);
        final boolean isExpanded = getWindow().getAttributes().layoutInDisplayCutoutMode ==
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;

        if (shouldExpand == isExpanded)
            return;

        WindowManager.LayoutParams attribs = getWindow().getAttributes();
        attribs.layoutInDisplayCutoutMode = shouldExpand ?
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES :
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
        getWindow().setAttributes(attribs);
    }

    private static final int REQUEST_CODE_SETTINGS = 0;
    private static final int REQUEST_IMPORT_PATCH_CODES = 1;
    private static final int REQUEST_CHANGE_DISC_FILE = 2;

    private void onMenuClosed() {
        enableFullscreenImmersive();

        if (AndroidHostInterface.getInstance().isEmulationThreadPaused())
            AndroidHostInterface.getInstance().pauseEmulationThread(false);
    }

    private boolean disableDialogMenuItem(AlertDialog dialog, int index) {
        final ListView listView = dialog.getListView();
        if (listView == null)
            return false;

        final View childItem = listView.getChildAt(index);
        if (childItem == null)
            return false;

        childItem.setEnabled(false);
        childItem.setClickable(false);
        childItem.setOnClickListener((v) -> {});
        return true;
    }

    private void showPauseMenu() {
        if (!mOnlineGame && !AndroidHostInterface.getInstance().isEmulationThreadPaused()) {
            AndroidHostInterface.getInstance().pauseEmulationThread(true);
        }

        if (mPauseMenu != null)
            mPauseMenu.close(false);

        mPauseMenu = new MenuDialogFragment(this);
        mPauseMenu.show(getSupportFragmentManager(), "MenuDialogFragment");
    }

    /**
     * PS1App: opens the netplay host/join dialog. The system remains paused
     * while the dialog is open; the dialog resumes it on dismissal.
     */
    public void showNetplayDialog() {
        NetplayDialogFragment dialog = new NetplayDialogFragment();
        dialog.show(getSupportFragmentManager(), "NetplayDialogFragment");
    }

    /**
     * PS1App: called when the netplay dialog is dismissed; mirrors onMenuClosed().
     */
    public void onNetplayDialogClosed() {
        enableFullscreenImmersive();
        if (AndroidHostInterface.getInstance().isEmulationThreadPaused())
            AndroidHostInterface.getInstance().pauseEmulationThread(false);
    }

    private void showSaveStateMenu(boolean saving) {
        if(mOnlineGame){
            if(roomHud!=null)roomHud.onlineSlots(saving);
            else android.widget.Toast.makeText(this,"اتصال بازی هنوز آماده نیست",0).show();
            return;
        }
        if(AndroidHostInterface.getInstance().netplayIsActive())return;
        final SaveStateInfo[] infos = AndroidHostInterface.getInstance().getSaveStateInfo(true);
        if (infos == null) {
            onMenuClosed();
            return;
        }

        final AlertDialog.Builder builder = new AlertDialog.Builder(this);
        final ListView listView = new ListView(this);
        listView.setAdapter(new SaveStateInfo.ListAdapter(this, infos));
        builder.setView(listView);
        builder.setOnDismissListener((dialog) -> {
            onMenuClosed();
        });

        final AlertDialog dialog = builder.create();

        listView.setOnItemClickListener((parent, view, position, id) -> {
            SaveStateInfo info = infos[position];
            if (saving) {
                AndroidHostInterface.getInstance().saveState(info.isGlobal(), info.getSlot());
            } else {
                AndroidHostInterface.getInstance().loadState(info.isGlobal(), info.getSlot());
            }
            dialog.dismiss();
        });

        dialog.show();
    }

    private void showTouchscreenControllerMenu() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_touchscreen_controller_settings);
        builder.setItems(R.array.emulation_touchscreen_menu, (dialogInterface, i) -> {
            switch (i) {
                case 0:     // Change Type
                {
                    // PS1App: switching the touchscreen controller mid-netplay
                    // rebuilds the input layer and desyncs the session
                    if (isNetplaySession()) {
                        android.widget.Toast.makeText(this,
                                "در بازی آنلاین نمی‌توان مدل دسته را عوض کرد؛ از صفحه اصلی برنامه تغییر بدهید",
                                android.widget.Toast.LENGTH_LONG).show();
                        onMenuClosed();
                        break;
                    }
                    final String currentValue = getStringSetting("Controller1/TouchscreenControllerView", "");
                    final String[] values = getResources().getStringArray(R.array.settings_touchscreen_controller_view_values);
                    int currentIndex = -1;
                    for (int k = 0; k < values.length; k++) {
                        if (currentValue.equals(values[k])) {
                            currentIndex = k;
                            break;
                        }
                    }

                    final AlertDialog.Builder subBuilder = new AlertDialog.Builder(this);
                    subBuilder.setTitle(R.string.dialog_touchscreen_controller_type);
                    subBuilder.setSingleChoiceItems(R.array.settings_touchscreen_controller_view_entries, currentIndex, (dialog, j) -> {
                        setStringSetting("Controller1/TouchscreenControllerView", values[j]);
                        updateControllers();
                    });
                    subBuilder.setNegativeButton(R.string.dialog_done, (dialog, which) -> {
                        dialog.dismiss();
                    });
                    subBuilder.setOnDismissListener(dialog -> onMenuClosed());
                    subBuilder.create().show();
                }
                break;

                case 1:     // Change Opacity
                {
                    if (mTouchscreenController != null) {
                        AlertDialog.Builder subBuilder = mTouchscreenController.createOpacityDialog(this);
                        subBuilder.setOnDismissListener(dialog -> onMenuClosed());
                        subBuilder.create().show();
                    } else {
                        onMenuClosed();
                    }

                }
                break;

                case 2:     // Add/Remove Buttons
                {
                    if (mTouchscreenController != null) {
                        AlertDialog.Builder subBuilder = mTouchscreenController.createAddRemoveButtonDialog(this);
                        subBuilder.setOnDismissListener(dialog -> onMenuClosed());
                        subBuilder.create().show();
                    } else {
                        onMenuClosed();
                    }
                }
                break;

                case 3:     // Edit Positions
                case 4:     // Edit Scale
                {
                    if (mTouchscreenController != null) {
                        // we deliberately don't call onMenuClosed() here to keep the system paused.
                        // but we need to re-enable immersive mode to get proper editing.
                        enableFullscreenImmersive();
                        mTouchscreenController.startLayoutEditing(
                                (i == 4) ? TouchscreenControllerView.EditMode.SCALE :
                                        TouchscreenControllerView.EditMode.POSITION);
                    } else {
                        // no controller
                        onMenuClosed();
                    }
                }
                break;
            }
        });

        builder.setOnCancelListener(dialogInterface -> onMenuClosed());
        builder.create().show();
    }

    private void showPatchesMenu() {
        final AlertDialog.Builder builder = new AlertDialog.Builder(this);

        final PatchCode[] codes = AndroidHostInterface.getInstance().getPatchCodeList();
        if (codes != null) {
            CharSequence[] items = new CharSequence[codes.length];
            boolean[] itemsChecked = new boolean[codes.length];
            for (int i = 0; i < codes.length; i++) {
                final PatchCode cc = codes[i];
                items[i] = cc.getDisplayText();
                itemsChecked[i] = cc.isEnabled();
            }

            builder.setMultiChoiceItems(items, itemsChecked, (dialogInterface, i, checked) -> {
                AndroidHostInterface.getInstance().setPatchCodeEnabled(i, checked);
            });
        }

        builder.setNegativeButton(R.string.emulation_activity_ok, (dialogInterface, i) -> {
            dialogInterface.dismiss();
        });
        builder.setNeutralButton(R.string.emulation_activity_import_patch_codes, (dialogInterface, i) -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(intent, getString(R.string.emulation_activity_choose_patch_code_file)), REQUEST_IMPORT_PATCH_CODES);
        });

        builder.setOnDismissListener(dialogInterface -> onMenuClosed());
        builder.create().show();
    }

    private void importPatchesFromFile(Uri uri) {
        String str = FileHelper.readStringFromUri(this, uri, 512 * 1024);
        if (str == null || !AndroidHostInterface.getInstance().importPatchCodesFromString(str)) {
            reportErrorOnUIThread(getString(R.string.emulation_activity_failed_to_import_patch_codes));
        }
    }

    private void startDiscChangeFromFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, getString(R.string.main_activity_choose_disc_image)), REQUEST_CHANGE_DISC_FILE);
    }

    private void showDiscChangeMenu() {
        final AndroidHostInterface hi = AndroidHostInterface.getInstance();

        if (!hi.hasMediaSubImages()) {
            startDiscChangeFromFile();
            return;
        }

        final String[] paths = AndroidHostInterface.getInstance().getMediaSubImageTitles();
        final int currentPath = AndroidHostInterface.getInstance().getMediaSubImageIndex();
        final int numPaths = (paths != null) ? paths.length : 0;

        AlertDialog.Builder builder = new AlertDialog.Builder(this);

        CharSequence[] items = new CharSequence[numPaths + 1];
        for (int i = 0; i < numPaths; i++)
            items[i] = FileHelper.getFileNameForPath(paths[i]);
        items[numPaths] = getString(R.string.emulation_activity_change_disc_select_new_file);

        builder.setSingleChoiceItems(items, (currentPath < numPaths) ? currentPath : -1, (dialogInterface, i) -> {
            dialogInterface.dismiss();
            onMenuClosed();

            if (i < numPaths) {
                AndroidHostInterface.getInstance().switchMediaSubImage(i);
            } else {
                startDiscChangeFromFile();
            }
        });
        builder.setOnCancelListener(dialogInterface -> onMenuClosed());
        builder.create().show();
    }

    private void showAchievementsPopup() {
        final Achievement[] achievements = AndroidHostInterface.getInstance().getCheevoList();
        if (achievements == null) {
            onMenuClosed();
            return;
        }

        final AchievementListFragment alf = new AchievementListFragment(achievements);
        alf.show(getSupportFragmentManager(), "fragment_achievement_list");
        alf.setOnDismissListener(dialog -> onMenuClosed());
    }

    /**
     * Touchscreen controller overlay
     */
    TouchscreenControllerView mTouchscreenController;

    public void updateControllers() {
        final int touchscreenControllerIndex = getIntSetting("TouchscreenController/PortIndex", 0);
        final String touchscreenControllerPrefix = String.format("Controller%d/", touchscreenControllerIndex + 1);
        final String controllerType = getStringSetting(touchscreenControllerPrefix + "Type", "DigitalController");
        final String viewType = getStringSetting("Controller1/TouchscreenControllerView", "digital");
        final boolean autoHideTouchscreenController = getBooleanSetting("Controller1/AutoHideTouchscreenController", false);
        final boolean touchGliding = getBooleanSetting("Controller1/TouchGliding", false);
        final boolean hapticFeedback = getBooleanSetting("Controller1/HapticFeedback", false);
        final boolean vibration = getBooleanSetting("Controller1/Vibration", false);
        final FrameLayout activityLayout = findViewById(R.id.frameLayout);

        Log.i("EmulationActivity", "Controller type: " + controllerType);
        Log.i("EmulationActivity", "View type: " + viewType);

        mContentView.updateInputDevices();
        AndroidHostInterface.getInstance().updateInputMap();

        final boolean hasAnyControllers = mContentView.hasAnyGamePads();
        if (controllerType.equals("None") || viewType.equals("none") || (hasAnyControllers && autoHideTouchscreenController)) {
            if (mTouchscreenController != null) {
                activityLayout.removeView(mTouchscreenController);
                mTouchscreenController = null;
            }
        } else {
            if (mTouchscreenController == null) {
                mTouchscreenController = new TouchscreenControllerView(this);
                activityLayout.addView(mTouchscreenController);
            }

            mTouchscreenController.init(touchscreenControllerIndex, controllerType, viewType, hapticFeedback, touchGliding);
        }

        if (vibration)
            mVibratorService = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        else
            mVibratorService = null;

        // Place notifications in the middle of the screen, rather then the bottom (because touchscreen).
        float notificationVerticalPosition = 1.0f;
        float notificationVerticalDirection = -1.0f;
        if (mTouchscreenController != null) {
            notificationVerticalPosition = 0.3f;
            notificationVerticalDirection = -1.0f;
        }
        AndroidHostInterface.getInstance().setFullscreenUINotificationVerticalPosition(
                notificationVerticalPosition, notificationVerticalDirection);
    }

    private InputManager.InputDeviceListener mInputDeviceListener;

    private void registerInputDeviceListener() {
        if (mInputDeviceListener != null)
            return;

        mInputDeviceListener = new InputManager.InputDeviceListener() {
            @Override
            public void onInputDeviceAdded(int i) {
                Log.i("EmulationActivity", String.format("InputDeviceAdded %d", i));
                updateControllers();
            }

            @Override
            public void onInputDeviceRemoved(int i) {
                Log.i("EmulationActivity", String.format("InputDeviceRemoved %d", i));
                updateControllers();
            }

            @Override
            public void onInputDeviceChanged(int i) {
                Log.i("EmulationActivity", String.format("InputDeviceChanged %d", i));
                updateControllers();
            }
        };

        InputManager inputManager = ((InputManager) getSystemService(Context.INPUT_SERVICE));
        if (inputManager != null)
            inputManager.registerInputDeviceListener(mInputDeviceListener, null);
    }

    private void unregisterInputDeviceListener() {
        if (mInputDeviceListener == null)
            return;

        InputManager inputManager = ((InputManager) getSystemService(Context.INPUT_SERVICE));
        if (inputManager != null)
            inputManager.unregisterInputDeviceListener(mInputDeviceListener);

        mInputDeviceListener = null;
    }

    private Vibrator mVibratorService;

    public void setVibration(boolean enabled) {
        if (mVibratorService == null)
            return;

        runOnUiThread(() -> {
            if (mVibratorService == null)
                return;

            if (enabled)
                mVibratorService.vibrate(1000);
            else
                mVibratorService.cancel();
        });
    }

    private boolean mSustainedPerformanceModeEnabled = false;

    private void updateSustainedPerformanceMode() {
        final boolean enabled = getBooleanSetting("Main/SustainedPerformanceMode", false);
        if (mSustainedPerformanceModeEnabled == enabled)
            return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            getWindow().setSustainedPerformanceMode(enabled);
            Log.i("EmulationActivity", String.format("%s sustained performance mode.", enabled ? "enabling" : "disabling"));
        } else {
            Log.e("EmulationActivity", "Sustained performance mode not supported.");
        }
        mSustainedPerformanceModeEnabled = enabled;

    }

    public static class MenuDialogFragment extends DialogFragment {
        private EmulationActivity emulationActivity;
        private boolean settingsChanged = false;

        public MenuDialogFragment(EmulationActivity emulationActivity) {
            this.emulationActivity = emulationActivity;
        }

        @Override
        public void onCreate(@Nullable Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setStyle(STYLE_NO_FRAME, R.style.EmulationActivityOverlay);
        }

        @Nullable
        @Override
        public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
            return inflater.inflate(R.layout.fragment_emulation_activity_overlay, container, false);
        }

        @Override
        public void onViewCreated(View view, Bundle savedInstanceState) {
            setContentFragment(new MenuSettingsFragment(this, emulationActivity), false);

            final ImageView coverView =((ImageView)view.findViewById(R.id.cover_image));
            if (emulationActivity.mGameCoverPath != null && !emulationActivity.mGameCoverPath.isEmpty()) {
                new ImageLoadTask(coverView).executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR,
                        emulationActivity.mGameCoverPath);
            } else if (emulationActivity.mGameTitle != null) {
                new GenerateCoverTask(getContext(), coverView, emulationActivity.mGameTitle)
                        .executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR);
            }
            coverView.setOnClickListener(v -> close(true));

            if (emulationActivity.mGameTitle != null)
              ((TextView)view.findViewById(R.id.title)).setText(emulationActivity.mGameTitle);

            if (emulationActivity.mGameCode != null && emulationActivity.mGamePath != null)
            {
              final String subtitle = String.format("%s - %s", emulationActivity.mGameCode,
                      FileHelper.getFileNameForPath(emulationActivity.mGamePath));
              ((TextView)view.findViewById(R.id.subtitle)).setText(subtitle);
            }

            ((ImageButton)view.findViewById(R.id.menu)).setOnClickListener(v -> onMenuClicked());
            ((ImageButton)view.findViewById(R.id.controller_settings)).setOnClickListener(v -> onControllerSettingsClicked());
            ((ImageButton)view.findViewById(R.id.settings)).setOnClickListener(v -> onSettingsClicked());
            ((ImageButton)view.findViewById(R.id.close)).setOnClickListener(v -> close(true));
        }

        @Override
        public void onCancel(@NonNull DialogInterface dialog) {
            onClosed(true);
        }

        private void onClosed(boolean resumeGame) {
            if (settingsChanged)
                emulationActivity.applySettings();

            if (resumeGame)
                emulationActivity.onMenuClosed();

            emulationActivity.mPauseMenu = null;
        }

        public void close(boolean resumeGame) {
            dismiss();
            onClosed(resumeGame);
        }

        private void setContentFragment(Fragment fragment, boolean transition) {
            FragmentTransaction transaction = getChildFragmentManager().beginTransaction();
            if (transition)
                transaction.setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out);
            transaction.replace(R.id.content, fragment).commit();
        }

        private void onMenuClicked() {
            setContentFragment(new MenuSettingsFragment(this, emulationActivity), true);
        }

        private void onControllerSettingsClicked() {
            ControllerSettingsCollectionFragment fragment = new ControllerSettingsCollectionFragment();
            setContentFragment(fragment, true);
            fragment.setMultitapModeChangedListener(this::onControllerSettingsClicked);
            settingsChanged = true;
        }

        private void onSettingsClicked() {
            setContentFragment(new SettingsCollectionFragment(), true);
            settingsChanged = true;
        }
    }

    public static class MenuSettingsFragment extends PreferenceFragmentCompat {
        private MenuDialogFragment menuDialogFragment;
        private EmulationActivity emulationActivity;

        public MenuSettingsFragment(MenuDialogFragment menuDialogFragment, EmulationActivity emulationActivity) {
            this.menuDialogFragment = menuDialogFragment;
            this.emulationActivity = emulationActivity;
        }

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferenceScreen(getPreferenceManager().createPreferenceScreen(getContext()));

            final boolean cheevosActive = AndroidHostInterface.getInstance().isCheevosActive();
            final boolean cheevosChallengeModeEnabled = AndroidHostInterface.getInstance().isCheevosChallengeModeActive();
            final boolean online = emulationActivity.isOnlineGame();
            final boolean netplayActive = AndroidHostInterface.getInstance().netplayIsActive();

            createPreference(R.string.emulation_menu_load_state, R.drawable.ic_baseline_folder_open_24, !cheevosChallengeModeEnabled && (online || !netplayActive), preference -> {
                menuDialogFragment.close(online);
                emulationActivity.showSaveStateMenu(false);
                return true;
            });
            createPreference(R.string.emulation_menu_save_state, R.drawable.ic_baseline_save_24, online || !netplayActive, preference -> {
                menuDialogFragment.close(online);
                emulationActivity.showSaveStateMenu(true);
                return true;
            });
            createPreference(R.string.emulation_menu_toggle_fast_forward, R.drawable.ic_baseline_fast_forward_24, !cheevosChallengeModeEnabled, preference -> {
                AndroidHostInterface.getInstance().setFastForwardEnabled(!AndroidHostInterface.getInstance().isFastForwardEnabled());
                menuDialogFragment.close(true);
                return true;
            });
            createPreference(R.string.emulation_menu_achievements, R.drawable.ic_baseline_trophy_24, cheevosActive, preference -> {
                menuDialogFragment.close(false);
                emulationActivity.showAchievementsPopup();
                return true;
            });
            createPreference(R.string.emulation_menu_exit_game, R.drawable.ic_baseline_exit_to_app_24, true, preference -> {
                menuDialogFragment.close(false);
                emulationActivity.mStopRequested = true;
                emulationActivity.finish();
                return true;
            });
            createPreference(R.string.emulation_menu_patch_codes, R.drawable.ic_baseline_tips_and_updates_24, !cheevosChallengeModeEnabled, preference -> {
                menuDialogFragment.close(false);
                emulationActivity.showPatchesMenu();
                return true;
            });
            createPreference(R.string.emulation_menu_change_disc, R.drawable.ic_baseline_album_24, true, preference -> {
                menuDialogFragment.close(false);
                emulationActivity.showDiscChangeMenu();
                return true;
            });
            createPreference(R.string.emulation_menu_touchscreen_controller_settings, R.drawable.ic_baseline_touch_app_24, true, preference -> {
                menuDialogFragment.close(false);
                emulationActivity.showTouchscreenControllerMenu();
                return true;
            });
            createPreference(R.string.emulation_menu_toggle_analog_mode, R.drawable.ic_baseline_gamepad_24, true, preference -> {
                AndroidHostInterface.getInstance().toggleControllerAnalogMode();
                menuDialogFragment.close(true);
                return true;
            });
            createPreference(R.string.emulation_menu_reset_console, R.drawable.ic_baseline_restart_alt_24, !netplayActive, preference -> {
                AndroidHostInterface.getInstance().resetSystem();
                menuDialogFragment.close(true);
                return true;
            });

            createPreference(R.string.emulation_menu_screenshot_cover, R.drawable.ic_baseline_photo_camera_24, true, preference -> {
                menuDialogFragment.close(false);
                emulationActivity.captureScreenshotAsCover();
                return true;
            });

            // PS1App: rollback netplay entry - only inside netplay sessions;
            // offline "play" has no multiplayer options in the menu.
            if (emulationActivity.isNetplaySession()) {
                createPreference("بازی شبکه‌ای (دو نفره)", R.drawable.ic_baseline_wifi_24, true, preference -> {
                    menuDialogFragment.close(false);
                    emulationActivity.showNetplayDialog();
                    return true;
                });
            }
        }

        private void createPreference(int titleId, int icon, boolean enabled, Preference.OnPreferenceClickListener action) {
            final Preference preference = new Preference(getContext());
            preference.setTitle(titleId);
            preference.setIcon(icon);
            preference.setOnPreferenceClickListener(action);
            preference.setEnabled(enabled);
            getPreferenceScreen().addPreference(preference);
        }

        private void createPreference(String title, int icon, boolean enabled, Preference.OnPreferenceClickListener action) {
            final Preference preference = new Preference(getContext());
            preference.setTitle(title);
            preference.setIcon(icon);
            preference.setOnPreferenceClickListener(action);
            preference.setEnabled(enabled);
            getPreferenceScreen().addPreference(preference);
        }
    }

    /**
     * Captures the current emulation frame and saves it as the game's cover image.
     * Uses PixelCopy (Android 7.0+) to grab pixels from the SurfaceView.
     * The PNG is saved to <user_dir>/covers/<game_title>.png, which is the same
     * location used by the "Choose Cover Image" feature in the game list, so the
     * cover is picked up automatically on the next game list refresh.
     */
    public void captureScreenshotAsCover() {
        if (mGameTitle == null || mGameTitle.isEmpty()) {
            Toast.makeText(this, R.string.toast_screenshot_no_game, Toast.LENGTH_SHORT).show();
            return;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            Toast.makeText(this, R.string.toast_screenshot_unsupported, Toast.LENGTH_LONG).show();
            return;
        }

        if (mContentView == null || mContentView.getWidth() == 0 || mContentView.getHeight() == 0) {
            Toast.makeText(this, R.string.toast_screenshot_no_surface, Toast.LENGTH_SHORT).show();
            return;
        }

        final int width = mContentView.getWidth();
        final int height = mContentView.getHeight();
        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);

        try {
            PixelCopy.request(mContentView, bitmap, copyResult -> {
                if (copyResult == PixelCopy.SUCCESS) {
                    // Crop out black borders (letterboxing) so only the actual
                    // game image is kept, then save as the cover image.
                    final Bitmap cropped = cropToContent(bitmap);
                    saveCoverBitmap(cropped);
                    if (cropped != bitmap) {
                        bitmap.recycle();
                    }
                } else {
                    runOnUiThread(() -> {
                        Toast.makeText(this, R.string.toast_screenshot_failed, Toast.LENGTH_SHORT).show();
                        bitmap.recycle();
                    });
                }
            }, mContentView.getHandler());
        } catch (Exception e) {
            Log.e("EmulationActivity", "PixelCopy failed", e);
            Toast.makeText(this, R.string.toast_screenshot_failed, Toast.LENGTH_SHORT).show();
            bitmap.recycle();
        }
    }

    /**
     * Detects the non-black content region of a bitmap and returns a cropped
     * copy containing only the game image. If no black borders are found, the
     * original bitmap is returned unchanged.
     *
     * This eliminates letterboxing (black bars above/below or left/right of
     * the game image) so the cover fills the grid cell without ugly borders.
     */
    private static Bitmap cropToContent(Bitmap bitmap) {
        final int width = bitmap.getWidth();
        final int height = bitmap.getHeight();
        if (width == 0 || height == 0)
            return bitmap;

        // Sample pixels to find the bounding box of non-black content.
        // We scan row-by-row and column-by-column, testing a sparse set of
        // pixels for speed. A pixel is "black" if all channels are very dark.
        final int threshold = 24; // pixels darker than this are considered black
        final int[] pixels = new int[width];

        int top = 0;
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
            if (rowHasContent(pixels, threshold)) {
                top = y;
                break;
            }
        }

        int bottom = height - 1;
        for (int y = height - 1; y >= 0; y--) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
            if (rowHasContent(pixels, threshold)) {
                bottom = y;
                break;
            }
        }

        // For left/right, scan columns (reuse pixels array if width <= height,
        // otherwise allocate a column buffer)
        final int[] colPixels = new int[height];
        int left = 0;
        for (int x = 0; x < width; x++) {
            bitmap.getPixels(colPixels, 0, 1, x, 0, 1, height);
            if (colHasContent(colPixels, threshold)) {
                left = x;
                break;
            }
        }

        int right = width - 1;
        for (int x = width - 1; x >= 0; x--) {
            bitmap.getPixels(colPixels, 0, 1, x, 0, 1, height);
            if (colHasContent(colPixels, threshold)) {
                right = x;
                break;
            }
        }

        // If the content region is essentially the full image, no cropping needed
        if (top <= 2 && bottom >= height - 3 && left <= 2 && right >= width - 3) {
            return bitmap;
        }

        // Guard against degenerate cases
        if (bottom <= top || right <= left) {
            return bitmap;
        }

        return Bitmap.createBitmap(bitmap, left, top, right - left + 1, bottom - top + 1);
    }

    private static boolean rowHasContent(int[] pixels, int threshold) {
        for (int pixel : pixels) {
            int r = (pixel >> 16) & 0xFF;
            int g = (pixel >> 8) & 0xFF;
            int b = pixel & 0xFF;
            if (r > threshold || g > threshold || b > threshold) {
                return true;
            }
        }
        return false;
    }

    private static boolean colHasContent(int[] pixels, int threshold) {
        for (int pixel : pixels) {
            int r = (pixel >> 16) & 0xFF;
            int g = (pixel >> 8) & 0xFF;
            int b = pixel & 0xFF;
            if (r > threshold || g > threshold || b > threshold) {
                return true;
            }
        }
        return false;
    }

    private void saveCoverBitmap(Bitmap bitmap) {
        final String coverFileName = String.format("%s/covers/%s.png",
                AndroidHostInterface.getUserDirectory(), sanitizeFileName(mGameTitle));
        try {
            final File coverFile = new File(coverFileName);
            final File coverDir = coverFile.getParentFile();
            if (coverDir != null && !coverDir.exists()) {
                coverDir.mkdirs();
            }
            final OutputStream outputStream = new FileOutputStream(coverFile);
            final boolean result = bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream);
            outputStream.close();
            bitmap.recycle();
            if (!result) {
                coverFile.delete();
                throw new Exception("Failed to compress bitmap.");
            }
            runOnUiThread(() ->
                    Toast.makeText(this, R.string.toast_screenshot_saved_as_cover, Toast.LENGTH_LONG).show());
        } catch (Exception e) {
            Log.e("EmulationActivity", "Failed to save cover image", e);
            bitmap.recycle();
            runOnUiThread(() ->
                    Toast.makeText(this, R.string.toast_screenshot_failed, Toast.LENGTH_SHORT).show());
        }
    }

    private static String sanitizeFileName(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }
}
