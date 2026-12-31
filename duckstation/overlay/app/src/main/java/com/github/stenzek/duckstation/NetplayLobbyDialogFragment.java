package com.github.stenzek.duckstation;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.Window;
import android.view.WindowManager;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.WriterException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.EnumMap;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PS1App: pre-game multiplayer lobby, ShareIt-style.
 *
 * Opened from the game launcher (before any game boots). Player 1 hosts a
 * lightweight UDP lobby on the game port and shows a QR invite; player 2
 * scans it in-dialog. Both sides see "connected", then the host presses
 * "start game": the lobby hands a NetplayAutoStart.Pending to the launcher,
 * both games boot, and the real GGPO session starts automatically.
 *
 * The lobby uses the SAME UDP port as the game session (8123 by default), so
 * the existing relay chain (BlueStacks) works for both phases without change.
 */
public class NetplayLobbyDialogFragment extends DialogFragment {

    private static final String PROTO = "NPL1";
    private static final int PEER_TIMEOUT_MS = 7000;
    private static final int HELLO_INTERVAL_MS = 700;
    private static final int PING_INTERVAL_MS = 2000;

    private static final String PREFS_NAME = "NetplaySettings";
    private static final int DEFAULT_PORT = 8123;
    private static final int PERM_CAMERA = 1001;
    private static final int PERM_LOCATION = 1002;

    private static final int MODE_SELECT = 0;
    private static final int MODE_HOST = 1;
    private static final int MODE_JOIN = 2;
    private static final int MODE_MANUAL = 3;

    private Handler mUiHandler;
    private Runnable mUiPoller;
    private ScrollView mScroll;
    private int mMode = MODE_SELECT;

    // Common widgets
    private TextView mStatusText;
    private LinearLayout mModePanel;

    // Host panel
    private LinearLayout mHostPanel;
    private LinearLayout mHostChecks;
    private TextView mHostPeerText;
    private Button mHostListenButton;
    private Button mHostStartGameButton;

    // Join panel
    private LinearLayout mJoinPanel;
    private LinearLayout mJoinChecks;
    private Button mScanQrButton;
    private TextureView mScannerView;
    private Button mCancelScanButton;
    private TextView mJoinManualToggle;
    private LinearLayout mJoinManualRow;
    private EditText mJoinAddressText;
    private Button mJoinConnectButton;

    // Manual panel
    private LinearLayout mManualPanel;
    private RadioButton mHostRadio;
    private RadioButton mJoinRadio;
    private EditText mNicknameText;
    private LinearLayout mManualAddressRow;
    private EditText mAddressText;
    private EditText mPortText;
    private EditText mPasswordText;
    private Button mManualGoButton;

    // QR invite display (host)
    private ImageView mQrImage;
    private TextView mQrLabel;

    // Lobby state
    private volatile boolean mLobbyRunning = false;
    private Thread mLobbyThread;
    private DatagramSocket mSocket;
    private volatile InetAddress mPeerAddr;
    private volatile int mPeerPort;
    private volatile String mPeerNick = "";
    private volatile boolean mPeerConnected = false;
    private volatile long mLastPeerSeen = 0;
    private volatile int mPeerPing = -1;
    private volatile boolean mGoReceived = false;
    private volatile boolean mGameLaunching = false;

    private int mLobbyPort = DEFAULT_PORT;
    private String mLocalNick = "بازیکن۱";
    private String mLocalPass = "";

    // QR scanner state
    private Camera mCamera;
    private HandlerThread mScannerThread;
    private Handler mScannerHandler;
    private final AtomicBoolean mDecoding = new AtomicBoolean(false);
    private volatile boolean mScanning = false;
    private int mPreviewWidth = 0;
    private int mPreviewHeight = 0;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NO_FRAME, R.style.EmulationActivityOverlay);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return buildUi();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mUiHandler = new Handler(Looper.getMainLooper());
        mUiPoller = new Runnable() {
            @Override
            public void run() {
                if (getView() == null)
                    return;
                updateLobbyStatus();
                mUiHandler.postDelayed(this, 500);
            }
        };
        mUiPoller.run();
    }

    @Override
    public void onStart() {
        super.onStart();
        // full-screen like the online flow so the checklist has room
        Window w = requireDialog().getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(null);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (mUiHandler != null && mUiPoller != null)
            mUiHandler.removeCallbacks(mUiPoller);
        stopScanner();
        closeLobby();
        if (mScannerThread != null) {
            mScannerThread.quitSafely();
            mScannerThread = null;
            mScannerHandler = null;
        }
    }

    @Override
    public void onCancel(@NonNull android.content.DialogInterface dialog) {
        super.onCancel(dialog);
        stopScanner();
        closeLobby();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERM_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startScanner();
            } else {
                mStatusText.setText("مجوز دوربین رد شد. برای اسکن QR باید مجوز بدهی (یا از ورود دستی استفاده کن).");
            }
        } else if (requestCode == PERM_LOCATION) {
            refreshChecksForCurrentMode();
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Lobby status polling
    //////////////////////////////////////////////////////////////////////////

    private void updateLobbyStatus() {
        if (mHostPeerText == null)
            return;
        final long now = SystemClock.elapsedRealtime();
        if (mPeerConnected && now - mLastPeerSeen > PEER_TIMEOUT_MS) {
            mPeerConnected = false;
            mPeerPing = -1;
        }
        if (mHostPanel.getVisibility() == View.VISIBLE && mLobbyRunning) {
            if (mPeerConnected) {
                mHostPeerText.setText("بازیکن دو وصل شد ✓  («" + mPeerNick + "»"
                        + (mPeerPing >= 0 ? " — پینگ: " + mPeerPing + "ms" : "") + ")");
                mHostPeerText.setTextColor(Color.argb(255, 130, 220, 160));
                mHostStartGameButton.setVisibility(View.VISIBLE);
            } else {
                mHostPeerText.setText("منتظر بازیکن دو… (کد QR را نشانش بده)");
                mHostPeerText.setTextColor(Color.argb(255, 235, 195, 90));
                mHostStartGameButton.setVisibility(View.GONE);
            }
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Mode switching
    //////////////////////////////////////////////////////////////////////////

    private void setMode(int mode) {
        mModePanel.setVisibility(mode == MODE_SELECT ? View.VISIBLE : View.GONE);
        mHostPanel.setVisibility(mode == MODE_HOST ? View.VISIBLE : View.GONE);
        mJoinPanel.setVisibility(mode == MODE_JOIN ? View.VISIBLE : View.GONE);
        mManualPanel.setVisibility(mode == MODE_MANUAL ? View.VISIBLE : View.GONE);
        if (mode == MODE_SELECT)
            stopScanner();
        if (mode == MODE_HOST || mode == MODE_JOIN)
            ensureLocationPermission();
        refreshChecksForCurrentMode();
        if (mScroll != null)
            mScroll.post(() -> mScroll.fullScroll(View.FOCUS_UP));
    }

    private void refreshChecksForCurrentMode() {
        if (mModePanel == null)
            return;
        if (mHostPanel.getVisibility() == View.VISIBLE)
            refreshHostChecks();
        if (mJoinPanel.getVisibility() == View.VISIBLE)
            refreshJoinChecks();
    }

    //////////////////////////////////////////////////////////////////////////
    // ShareIt-like automatic checks
    //////////////////////////////////////////////////////////////////////////

    private void addCheckRow(LinearLayout container, int level, String text,
                             String actionLabel, View.OnClickListener action) {
        final TextView tv = new TextView(requireContext());
        final String prefix = level == 0 ? "✅ " : (level == 1 ? "⚠️ " : "❌ ");
        tv.setText(prefix + text);
        tv.setTextSize(13);
        tv.setTextColor(level == 0 ? Color.argb(255, 130, 220, 160)
                : (level == 1 ? Color.argb(255, 235, 195, 90) : Color.argb(255, 240, 110, 110)));
        tv.setPadding(0, dp(6), 0, dp(2));
        container.addView(tv, matchWrap());
        if (action != null) {
            final Button b = makeOutlineButton(actionLabel);
            b.setOnClickListener(action);
            final LinearLayout.LayoutParams p = wrapWrap();
            p.topMargin = dp(2);
            container.addView(b, p);
        }
    }

    private void refreshHostChecks() {
        if (mHostChecks == null)
            return;
        mHostChecks.removeAllViews();

        if (isVpnActive()) {
            addCheckRow(mHostChecks, 2, "VPN روشنه! برای اتصال مستقیم دو نفره باید خاموشش کنی.",
                    "رفتن به تنظیمات VPN", v -> openSettings(android.provider.Settings.ACTION_VPN_SETTINGS));
        }

        final String ip = getActiveIpAddress();
        if (ip == null) {
            addCheckRow(mHostChecks, 2, "به هیچ شبکه‌ای وصل نیستی. وای‌فای یا هات‌اسپات را روشن کن.",
                    "رفتن به تنظیمات وای‌فای", v -> openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS));
        } else {
            final String ssid = getSsid();
            if (ip.startsWith("10.0.2.")) {
                addCheckRow(mHostChecks, 0, "شبکه فعال (شبیه‌ساز) — اتصال از طریق رله انجام می‌شود.", null, null);
            } else if (isHotspotEnabled()) {
                addCheckRow(mHostChecks, 0, "هات‌اسپات تو روشن است — بازیکن دو باید به این هات‌اسپات وصل شود.", null, null);
            } else if (isWifiConnected()) {
                addCheckRow(mHostChecks, 0, "وای‌فای متصل است" + (ssid != null ? ": " + ssid : "")
                        + " — بازیکن دو باید به همین وای‌فای وصل باشد.", null, null);
            } else {
                addCheckRow(mHostChecks, 1, "وای‌فای وصل نیست. ساده‌ترین راه (مثل شیرایت): هات‌اسپات گوشی را روشن کن تا بازیکن دو به آن وصل شود.",
                        "رفتن به تنظیمات هات‌اسپات", v -> openTetherSettings());
            }
        }
    }

    private void refreshJoinChecks() {
        if (mJoinChecks == null)
            return;
        mJoinChecks.removeAllViews();

        if (isVpnActive()) {
            addCheckRow(mJoinChecks, 2, "VPN روشنه! برای اتصال مستقیم دو نفره باید خاموشش کنی.",
                    "رفتن به تنظیمات VPN", v -> openSettings(android.provider.Settings.ACTION_VPN_SETTINGS));
        }

        final String ip = getActiveIpAddress();
        if (ip == null) {
            addCheckRow(mJoinChecks, 2, "به هیچ شبکه‌ای وصل نیستی. به وای‌فای میزبان یا هات‌اسپاتش وصل شو.",
                    "رفتن به تنظیمات وای‌فای", v -> openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS));
        } else {
            final String ssid = getSsid();
            addCheckRow(mJoinChecks, 0, "شبکه فعال است" + (ssid != null ? ": " + ssid : "")
                    + " — باید همان شبکه بازیکن یک باشی.", null, null);
        }

        if (isCellularActive()) {
            addCheckRow(mJoinChecks, 1, "دیتای موبایل روشنه — بهتره خاموشش کنی تا اتصال از شبکه مشترک انجام شود.", null, null);
        }

        if (!isCameraGranted()) {
            addCheckRow(mJoinChecks, 1, "برای اسکن QR باید مجوز دوربین بدهی.",
                    "دادن مجوز دوربین", v -> ensureCameraPermission());
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Network helpers
    //////////////////////////////////////////////////////////////////////////

    private String getActiveIpAddress() {
        try {
            String any = null, preferred = null;
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
                 en != null && en.hasMoreElements(); ) {
                NetworkInterface intf = en.nextElement();
                try {
                    if (!intf.isUp() || intf.isLoopback())
                        continue;
                } catch (Throwable t) {
                    continue;
                }
                final String name = intf.getName() == null ? "" : intf.getName();
                for (Enumeration<InetAddress> enumIp = intf.getInetAddresses(); enumIp.hasMoreElements(); ) {
                    InetAddress addr = enumIp.nextElement();
                    if (addr.isLoopbackAddress() || !(addr instanceof Inet4Address))
                        continue;
                    final String s = addr.getHostAddress();
                    if (any == null)
                        any = s;
                    if (preferred == null && (name.contains("wlan") || name.contains("eth")
                            || name.contains("ap") || name.contains("swlan")))
                        preferred = s;
                }
            }
            return preferred != null ? preferred : any;
        } catch (Throwable t) {
            return null;
        }
    }

    /** IP to embed in the invite QR (BlueStacks NAT-aware). */
    private String getQrInviteIp() {
        final String ip = getActiveIpAddress();
        if (ip != null && ip.startsWith("10.0.2."))
            return "10.0.2.2";
        return ip;
    }

    private String getSsid() {
        try {
            if (!isLocationGranted())
                return null;
            WifiManager wm = (WifiManager) requireContext().getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null)
                return null;
            WifiInfo info = wm.getConnectionInfo();
            if (info == null)
                return null;
            String s = info.getSSID();
            if (s == null || s.isEmpty() || s.equals("<unknown ssid>") || s.equals("0x"))
                return null;
            if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2)
                s = s.substring(1, s.length() - 1);
            return s;
        } catch (Throwable t) {
            return null;
        }
    }

    private boolean isWifiConnected() {
        try {
            WifiManager wm = (WifiManager) requireContext().getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null)
                return false;
            WifiInfo info = wm.getConnectionInfo();
            return info != null && info.getNetworkId() != -1 && info.getIpAddress() != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isHotspotEnabled() {
        try {
            WifiManager wm = (WifiManager) requireContext().getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                try {
                    java.lang.reflect.Method m = wm.getClass().getMethod("isWifiApEnabled");
                    m.setAccessible(true);
                    Object r = m.invoke(wm);
                    if (r instanceof Boolean)
                        return (Boolean) r;
                } catch (Throwable ignored) {
                }
                try {
                    java.lang.reflect.Method m = wm.getClass().getMethod("getWifiApState");
                    m.setAccessible(true);
                    Object r = m.invoke(wm);
                    if (r instanceof Integer) {
                        final int st = (Integer) r;
                        if (st == 12 || st == 13)
                            return true;
                    }
                } catch (Throwable ignored) {
                }
            }
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
                 en != null && en.hasMoreElements(); ) {
                NetworkInterface intf = en.nextElement();
                for (Enumeration<InetAddress> e2 = intf.getInetAddresses(); e2.hasMoreElements(); ) {
                    InetAddress a = e2.nextElement();
                    if (a instanceof Inet4Address) {
                        final String s = a.getHostAddress();
                        if (s.startsWith("192.168.43.") || s.startsWith("192.168.44."))
                            return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean isVpnActive() {
        try {
            ConnectivityManager cm = (ConnectivityManager) requireContext().getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null)
                return false;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
                    return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean isCellularActive() {
        try {
            ConnectivityManager cm = (ConnectivityManager) requireContext().getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null)
                return false;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                        && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                    return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean isCameraGranted() {
        try {
            return ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isLocationGranted() {
        try {
            return ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void ensureCameraPermission() {
        if (isCameraGranted()) {
            startScanner();
            return;
        }
        try {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, PERM_CAMERA);
        } catch (Throwable t) {
            mStatusText.setText("گرفتن مجوز دوربین ممکن نشد.");
        }
    }

    private void ensureLocationPermission() {
        if (isLocationGranted())
            return;
        try {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, PERM_LOCATION);
        } catch (Throwable ignored) {
        }
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    private void openTetherSettings() {
        try {
            startActivity(new Intent("android.settings.TETHER_SETTINGS"));
        } catch (Throwable t) {
            openSettings(android.provider.Settings.ACTION_WIRELESS_SETTINGS);
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Lobby networking (lightweight UDP protocol, same port as the game)
    //////////////////////////////////////////////////////////////////////////

    private String mGuestHostIp = null;
    private int mGuestHostPort = DEFAULT_PORT;

    private void closeLobby() {
        mLobbyRunning = false;
        final DatagramSocket s = mSocket;
        mSocket = null;
        if (s != null && !s.isClosed()) {
            try {
                s.close();
            } catch (Throwable ignored) {
            }
        }
        mLobbyThread = null;
        mPeerConnected = false;
    }

    private static void sendUdp(DatagramSocket socket, String msg, InetAddress addr, int port) {
        try {
            final byte[] d = msg.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            socket.send(new DatagramPacket(d, d.length, addr, port));
        } catch (Throwable ignored) {
        }
    }

    private void checkPeerTimeout() {
        if (mPeerConnected && SystemClock.elapsedRealtime() - mLastPeerSeen > PEER_TIMEOUT_MS)
            mPeerConnected = false;
    }

    private void startLobbyHost() {
        if (mLobbyRunning)
            return;
        final boolean manual = (mMode == MODE_MANUAL);
        mLobbyPort = manual ? parsePort(mPortText) : prefPort();
        if (mLobbyPort <= 0) {
            mStatusText.setText("پورت نامعتبر است.");
            return;
        }
        mLocalNick = manual ? textOr(mNicknameText, "بازیکن۱") : prefString("nickname", "بازیکن۱");
        mLocalPass = manual ? textOr(mPasswordText, "") : prefString("pass", "");
        mPeerConnected = false;
        mGoReceived = false;
        mLobbyRunning = true;
        final int port = mLobbyPort;
        final String pass = mLocalPass;
        mLobbyThread = new Thread(() -> hostLobbyLoop(port, pass), "NetplayLobbyHost");
        mLobbyThread.start();
        mHostListenButton.setVisibility(View.GONE);

        final String qrIp = getQrInviteIp();
        if (qrIp != null) {
            showQrCode(qrIp, port, mLocalNick, mLocalPass);
            mStatusText.setText("لابی فعال است — کد QR را به بازیکن دو نشان بده.");
        } else {
            mStatusText.setText("لابی فعال است، اما آدرس IP پیدا نشد.");
        }
        savePrefs();
    }

    private void hostLobbyLoop(final int port, final String pass) {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket(port);
            mSocket = socket;
            socket.setSoTimeout(500);
            final byte[] buf = new byte[512];
            while (mLobbyRunning) {
                final DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(pkt);
                } catch (SocketTimeoutException e) {
                    checkPeerTimeout();
                    continue;
                } catch (Throwable t) {
                    break;
                }
                final String msg = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(),
                        java.nio.charset.StandardCharsets.UTF_8).trim();
                final InetAddress from = pkt.getAddress();
                final int fromPort = pkt.getPort();
                if (msg.startsWith(PROTO + "|HELLO|")) {
                    final String[] parts = msg.split("\\|");
                    final String nick = parts.length > 2 && !parts[2].isEmpty() ? parts[2] : "بازیکن۲";
                    final String guestPass = parts.length > 3 ? parts[3] : "";
                    if (!pass.isEmpty() && !pass.equals(guestPass)) {
                        sendUdp(socket, "NPL1|DENY", from, fromPort);
                    } else {
                        mPeerAddr = from;
                        mPeerPort = fromPort;
                        mPeerNick = nick;
                        mLastPeerSeen = SystemClock.elapsedRealtime();
                        if (!mPeerConnected) {
                            mPeerConnected = true;
                            sendUdp(socket, "NPL1|WELCOME|" + mLocalNick, from, fromPort);
                        }
                    }
                } else if (msg.startsWith(PROTO + "|PING|")) {
                    mPeerAddr = from;
                    mPeerPort = fromPort;
                    mLastPeerSeen = SystemClock.elapsedRealtime();
                    sendUdp(socket, msg.replace("PING", "PONG"), from, fromPort);
                } else if (msg.startsWith(PROTO + "|BYE")) {
                    mPeerConnected = false;
                }
                checkPeerTimeout();
            }
        } catch (Throwable t) {
            postMain(() -> {
                if (mLobbyRunning && mStatusText != null)
                    mStatusText.setText("خطا در لابی: " + t.getMessage());
            });
        } finally {
            if (socket != null && !socket.isClosed())
                try {
                    socket.close();
                } catch (Throwable ignored) {
                }
        }
    }

    private void connectAsGuest(final String ip, final int port) {
        if (mLobbyRunning)
            return;
        final boolean manual = (mMode == MODE_MANUAL);
        mLocalNick = manual ? textOr(mNicknameText, "بازیکن۲") : prefString("nickname", "بازیکن۲");
        mLocalPass = manual ? textOr(mPasswordText, "") : prefString("pass", "");
        mGuestHostIp = ip;
        mGuestHostPort = port;
        mPeerConnected = false;
        mGoReceived = false;
        mLobbyRunning = true;
        final String nick = mLocalNick, pass = mLocalPass;
        mLobbyThread = new Thread(() -> guestLobbyLoop(ip, port, nick, pass), "NetplayLobbyGuest");
        mLobbyThread.start();
        mStatusText.setText("در حال اتصال به " + ip + "…");
        savePrefs();
    }

    private void guestLobbyLoop(final String ip, final int port, final String nick, final String pass) {
        DatagramSocket socket = null;
        try {
            final InetAddress hostAddr = InetAddress.getByName(ip);
            socket = new DatagramSocket();
            mSocket = socket;
            socket.setSoTimeout(600);
            final byte[] buf = new byte[512];
            boolean welcomed = false;
            long lastHello = 0, lastPing = 0;
            while (mLobbyRunning && !mGoReceived) {
                final long now = SystemClock.elapsedRealtime();
                if (!welcomed && now - lastHello >= HELLO_INTERVAL_MS) {
                    lastHello = now;
                    sendUdp(socket, "NPL1|HELLO|" + nick + "|" + pass, hostAddr, port);
                }
                if (welcomed && now - lastPing >= PING_INTERVAL_MS) {
                    lastPing = now;
                    sendUdp(socket, "NPL1|PING|" + now, hostAddr, port);
                }
                final DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(pkt);
                } catch (SocketTimeoutException e) {
                    if (welcomed && SystemClock.elapsedRealtime() - Math.max(lastPing, lastHello) > PEER_TIMEOUT_MS) {
                        welcomed = false;
                        mPeerConnected = false;
                        postMain(() -> {
                            if (mStatusText != null)
                                mStatusText.setText("اتصال قطع شد — دوباره تلاش می‌کنم…");
                        });
                    }
                    continue;
                } catch (Throwable t) {
                    break;
                }
                final String msg = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(),
                        java.nio.charset.StandardCharsets.UTF_8).trim();
                if (msg.startsWith("NPL1|WELCOME|")) {
                    if (!welcomed) {
                        welcomed = true;
                        mPeerConnected = true;
                        mLastPeerSeen = SystemClock.elapsedRealtime();
                        final String hostNick = msg.length() > 13 ? msg.substring(13) : "میزبان";
                        postMain(() -> {
                            if (mStatusText != null)
                                mStatusText.setText("وصل شد ✓ (میزبان: " + hostNick + ") — منتظر شروع بازی توسط میزبان…");
                        });
                    }
                } else if (msg.startsWith("NPL1|PONG|")) {
                    mLastPeerSeen = SystemClock.elapsedRealtime();
                    try {
                        mPeerPing = (int) (mLastPeerSeen - Long.parseLong(msg.substring(11).trim()));
                    } catch (Throwable ignored) {
                    }
                } else if (msg.startsWith("NPL1|DENY")) {
                    mLobbyRunning = false;
                    postMain(() -> {
                        if (mStatusText != null)
                            mStatusText.setText("رمز جلسه اشتباه است — رمز درست را از میزبان بگیر.");
                    });
                    break;
                } else if (msg.startsWith("NPL1|GO")) {
                    mGoReceived = true;
                    break;
                }
            }
        } catch (Throwable t) {
            postMain(() -> {
                if (mStatusText != null)
                    mStatusText.setText("خطا در اتصال: " + t.getMessage());
            });
        } finally {
            if (socket != null && !socket.isClosed())
                try {
                    socket.close();
                } catch (Throwable ignored) {
                }
        }
        if (mGoReceived && mLobbyRunning) {
            postMain(this::onHostStartedGame);
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Starting the game (both sides)
    //////////////////////////////////////////////////////////////////////////

    private void hostStartGame() {
        if (!mPeerConnected || mGameLaunching)
            return;
        mGameLaunching = true;
        mStatusText.setText("دستور شروع ارسال شد — اجرای بازی…");
        NetplayAutoStart.set(new NetplayAutoStart.Pending(true, mLocalNick, null, mLocalPass,
                mLobbyPort, prefInt("delay", 1)));
        final DatagramSocket s = mSocket;
        final InetAddress a = mPeerAddr;
        final int p = mPeerPort;
        new Thread(() -> {
            if (s != null && a != null) {
                for (int i = 0; i < 3; i++) {
                    sendUdp(s, "NPL1|GO", a, p);
                    try {
                        Thread.sleep(250);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }
            closeLobby();
            postMain(this::launchGameAndClose);
        }, "NetplayGo").start();
    }

    private void onHostStartedGame() {
        if (mGameLaunching)
            return;
        mGameLaunching = true;
        mStatusText.setText("میزبان شروع کرد! اجرای بازی…");
        NetplayAutoStart.set(new NetplayAutoStart.Pending(false, mLocalNick, mGuestHostIp, mLocalPass,
                mGuestHostPort, prefInt("delay", 1)));
        closeLobby();
        launchGameAndClose();
    }

    private void launchGameAndClose() {
        if (getActivity() instanceof GameLauncherActivity) {
            ((GameLauncherActivity) getActivity()).launchGameForNetplay();
            dismissAllowingStateLoss();
        } else {
            mStatusText.setText("برای شروع بازی، صفحه اصلی را باز کن.");
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // QR invite: generate (host) + parse (guest)
    //////////////////////////////////////////////////////////////////////////

    private void showQrCode(String ip, int port, String nickname, String password) {
        final String content = String.format(Locale.US, "duckstation://netplay?ip=%s&port=%d&nick=%s&pass=%s",
                ip, port, nickname == null ? "" : nickname, password == null ? "" : password);
        try {
            final QRCodeWriter writer = new QRCodeWriter();
            final com.google.zxing.common.BitMatrix matrix =
                    writer.encode(content, BarcodeFormat.QR_CODE, 400, 400);
            final int w = matrix.getWidth();
            final int h = matrix.getHeight();
            final Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < h; y++)
                    bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
            }
            mQrImage.setImageBitmap(bitmap);
            mQrLabel.setText("کد دعوت (بازیکن دو این را اسکن کند):\nIP: " + ip + " — پورت: " + port);
            mQrLabel.setVisibility(View.VISIBLE);
            mQrImage.setVisibility(View.VISIBLE);
            if (mScroll != null)
                mScroll.post(() -> mScroll.fullScroll(View.FOCUS_DOWN));
        } catch (WriterException e) {
            mStatusText.setText("خطا در ساخت کد QR.");
        }
    }

    private void applyQrResult(String content) {
        if (content == null || !content.startsWith("duckstation://netplay?")) {
            mStatusText.setText("این کد QR مال بازی شبکه‌ای نیست.");
            return;
        }
        final String query = content.substring("duckstation://netplay?".length());
        String ip = null, port = null, nick = null, pass = null;
        for (String param : query.split("&")) {
            final String[] kv = param.split("=", 2);
            if (kv.length == 2) {
                switch (kv[0]) {
                    case "ip":
                        ip = kv[1];
                        break;
                    case "port":
                        port = kv[1];
                        break;
                    case "nick":
                        nick = kv[1];
                        break;
                    case "pass":
                        pass = kv[1];
                        break;
                }
            }
        }
        ip = toAsciiDigits(ip);
        if (ip == null || ip.isEmpty()) {
            mStatusText.setText("کد QR نامعتبر است.");
            return;
        }
        int p = DEFAULT_PORT;
        try {
            if (port != null && !port.isEmpty())
                p = Integer.parseInt(toAsciiDigits(port));
        } catch (Throwable ignored) {
        }
        if (nick != null && !nick.isEmpty())
            mNicknameText.setText(nick);
        if (pass != null && !pass.isEmpty())
            mPasswordText.setText(pass);
        mJoinAddressText.setText(ip);
        mAddressText.setText(ip);
        mPortText.setText(String.valueOf(p));
        savePrefs();
        mStatusText.setText("میزبان پیدا شد! در حال اتصال…");
        connectAsGuest(ip, p);
    }

    private void postMain(Runnable r) {
        new Handler(Looper.getMainLooper()).post(r);
    }

    //////////////////////////////////////////////////////////////////////////
    // QR scanner (in-dialog, camera1 + zxing core)
    //////////////////////////////////////////////////////////////////////////

    private void startScanner() {
        if (mScanning)
            return;
        if (mScannerView == null)
            return;
        if (mScannerThread == null) {
            mScannerThread = new HandlerThread("QrScanThreadLobby");
            mScannerThread.start();
            mScannerHandler = new Handler(mScannerThread.getLooper());
        }
        mScanning = true;
        mScannerView.setVisibility(View.VISIBLE);
        mCancelScanButton.setVisibility(View.VISIBLE);
        if (mScroll != null)
            mScroll.post(() -> mScroll.fullScroll(View.FOCUS_DOWN));
        mStatusText.setText("کد QR بازیکن یک را داخل کادر بگیر…");
    }

    private void stopScanner() {
        final boolean was = mScanning;
        mScanning = false;
        if (!was && mCamera == null && mScannerView != null
                && mScannerView.getVisibility() == View.GONE)
            return;
        releaseCameraNow();
        postMain(() -> {
            if (mScannerView != null)
                mScannerView.setVisibility(View.GONE);
            if (mCancelScanButton != null)
                mCancelScanButton.setVisibility(View.GONE);
        });
    }

    private void releaseCameraNow() {
        final Camera cam;
        synchronized (mDecoding) {
            cam = mCamera;
            mCamera = null;
        }
        if (cam == null)
            return;
        try {
            cam.setPreviewCallbackWithBuffer(null);
        } catch (Throwable ignored) {
        }
        try {
            cam.stopPreview();
        } catch (Throwable ignored) {
        }
        try {
            cam.release();
        } catch (Throwable ignored) {
        }
    }

    private void openCameraOn(final SurfaceTexture st) {
        try {
            final Camera cam = Camera.open();
            synchronized (mDecoding) {
                mCamera = cam;
            }
            final Camera.Parameters p = cam.getParameters();
            Camera.Size best = null;
            final List<Camera.Size> sizes = p.getSupportedPreviewSizes();
            if (sizes != null) {
                for (Camera.Size s : sizes) {
                    if (s.width >= 640 && s.width <= 1280 && s.height < s.width) {
                        if (best == null || s.width < best.width)
                            best = s;
                    }
                }
                if (best == null)
                    best = sizes.get(sizes.size() / 2);
            }
            if (best != null)
                p.setPreviewSize(best.width, best.height);
            p.setPreviewFormat(android.graphics.ImageFormat.NV21);
            try {
                final List<String> modes = p.getSupportedFocusModes();
                if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO))
                    p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
            } catch (Throwable ignored) {
            }
            cam.setParameters(p);
            final Camera.Size ps = p.getPreviewSize();
            mPreviewWidth = ps.width;
            mPreviewHeight = ps.height;
            cam.setPreviewTexture(st);
            final int bufSize = ps.width * ps.height * 3 / 2;
            for (int i = 0; i < 3; i++)
                cam.addCallbackBuffer(new byte[bufSize]);
            cam.setPreviewCallbackWithBuffer(mPreviewCallback);
            cam.startPreview();
        } catch (Throwable e) {
            postMain(() -> {
                mStatusText.setText("دوربین در دسترس نیست. مجوز دوربین را بده یا از «ورود دستی» استفاده کن.");
                stopScanner();
            });
        }
    }

    private final Camera.PreviewCallback mPreviewCallback = new Camera.PreviewCallback() {
        @Override
        public void onPreviewFrame(final byte[] data, final Camera camera) {
            if (!mScanning || !mDecoding.compareAndSet(false, true)) {
                try {
                    camera.addCallbackBuffer(data);
                } catch (Throwable ignored) {
                }
                return;
            }
            final int w = mPreviewWidth;
            final int h = mPreviewHeight;
            if (mScannerHandler == null) {
                mDecoding.set(false);
                try {
                    camera.addCallbackBuffer(data);
                } catch (Throwable ignored) {
                }
                return;
            }
            mScannerHandler.post(() -> decodeQrFrame(data, w, h));
        }
    };

    private void decodeQrFrame(final byte[] data, final int width, final int height) {
        String text = null;
        try {
            if (data != null && width > 0 && height > 0) {
                final int side = Math.min(width, height) * 9 / 10;
                final int left = (width - side) / 2;
                final int top = (height - side) / 2;
                final PlanarYUVLuminanceSource src =
                        new PlanarYUVLuminanceSource(data, width, height, left, top, side, side, false);
                final Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
                hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
                text = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src)), hints).getText();
            }
        } catch (Throwable ignored) {
            text = null;
        }

        if (text != null && mScanning) {
            final String t = text;
            postMain(() -> {
                stopScanner();
                applyQrResult(t);
            });
        }

        mDecoding.set(false);
        if (mScanning) {
            final Camera cam;
            synchronized (mDecoding) {
                cam = mCamera;
            }
            if (cam != null) {
                try {
                    cam.addCallbackBuffer(data);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // UI construction (programmatic, so no layout resources are needed)
    //////////////////////////////////////////////////////////////////////////

    private View buildUi() {
        final ScrollView scroll = new ScrollView(requireContext());
        mScroll = scroll;
        // same dark gradient as the online flow (theme-safe: hardcoded dark,
        // because the texts here are styled for dark backgrounds)
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF241E36, 0xFF121220});
        scroll.setBackground(bg);
        scroll.setFillViewport(true);

        final LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(16));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Title
        final TextView title = new TextView(requireContext());
        title.setText("شبکهٔ محلی");
        title.setTypeface(NetplayUiKit.font(requireContext(),"Bold"));
        title.setCompoundDrawables(null,ArcadeUi.icon(requireContext(),"lan",0xff78eed0,32),null,null);
        title.setCompoundDrawablePadding(dp(6));
        title.setTextSize(19);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        root.addView(title, matchWrap());

        // Status line
        mStatusText = new TextView(requireContext());
        mStatusText.setText("هر دو دستگاه را به یک وای‌فای یا هات‌اسپات وصل کنید.");
        mStatusText.setTextSize(14);
        mStatusText.setTextColor(Color.argb(255, 130, 220, 160));
        mStatusText.setGravity(Gravity.CENTER);
        mStatusText.setPadding(0, dp(8), 0, dp(4));
        root.addView(mStatusText, matchWrap());

        // ---- Mode select panel ----
        mModePanel = new LinearLayout(requireContext());
        mModePanel.setOrientation(LinearLayout.VERTICAL);
        mModePanel.setPadding(dp(14),dp(16),dp(14),dp(16));
        mModePanel.setBackground(ArcadeUi.surface(requireContext(),0xff302a42,0xff1d1b2f,20));
        root.addView(mModePanel, matchWrap());

        final TextView pickText = new TextView(requireContext());
        pickText.setText("نقشت را انتخاب کن. هر دو دستگاه باید همین بازی را داشته باشند.");
        pickText.setTextSize(13);
        pickText.setTextColor(Color.argb(220, 200, 200, 210));
        mModePanel.addView(pickText, matchWrap());

        final Button p1 = makeColoredButton("ساخت اتاق   •   میزبان", Color.rgb(58, 168, 92));
        p1.setTextColor(0xff21142a);
        p1.setBackground(NetplayUiKit.ripple(requireContext(),ArcadeUi.surface(requireContext(),0xffffb558,0xffff846a,16)));
        p1.setOnClickListener(v -> setMode(MODE_HOST));
        final LinearLayout.LayoutParams p1p = matchWrap();
        p1p.height = dp(56);
        p1p.topMargin = dp(10);
        mModePanel.addView(p1, p1p);

        final Button p2 = makeColoredButton("پیوستن به اتاق   •   مهمان", Color.rgb(28, 138, 200));
        p2.setBackground(NetplayUiKit.ripple(requireContext(),ArcadeUi.surface(requireContext(),0xff325cd1,0xff376cea,16)));
        p2.setOnClickListener(v -> setMode(MODE_JOIN));
        final LinearLayout.LayoutParams p2p = matchWrap();
        p2p.height = dp(56);
        p2p.topMargin = dp(10);
        mModePanel.addView(p2, p2p);

        final Button manual = makeAccentOutlineButton("اتصال دستی با آدرس IP");
        manual.setOnClickListener(v -> setMode(MODE_MANUAL));
        final LinearLayout.LayoutParams mp = matchWrap();
        mp.height = dp(44);
        mp.topMargin = dp(14);
        mModePanel.addView(manual, mp);
        TextView leave=NetplayUiKit.button(requireContext(),"بازگشت به خانه",NetplayUiKit.BTN_GHOST,v->dismiss());
        leave.setTextColor(0xffe6e1f4);mModePanel.addView(leave,matchWrap());

        // ---- Host panel ----
        mHostPanel = new LinearLayout(requireContext());
        mHostPanel.setOrientation(LinearLayout.VERTICAL);
        mHostPanel.setPadding(0, dp(10), 0, 0);
        mHostPanel.setVisibility(View.GONE);
        root.addView(mHostPanel, matchWrap());

        mHostPanel.addView(makeBackLink(), matchWrap());

        mHostChecks = new LinearLayout(requireContext());
        mHostChecks.setOrientation(LinearLayout.VERTICAL);
        mHostPanel.addView(mHostChecks, matchWrap());

        mHostPeerText = new TextView(requireContext());
        mHostPeerText.setText("منتظر بازیکن دو…");
        mHostPeerText.setTextSize(14);
        mHostPeerText.setTextColor(Color.argb(255, 235, 195, 90));
        mHostPeerText.setPadding(0, dp(8), 0, dp(4));
        mHostPanel.addView(mHostPeerText, matchWrap());

        mHostListenButton = makeButton("شروع اتصال (نمایش QR)");
        mHostListenButton.setOnClickListener(v -> startLobbyHost());
        final LinearLayout.LayoutParams hlParams = matchWrap();
        hlParams.height = dp(50);
        hlParams.topMargin = dp(10);
        mHostPanel.addView(mHostListenButton, hlParams);

        mHostStartGameButton = makeColoredButton("🎮 شروع بازی (هر دو دستگاه)", Color.rgb(58, 168, 92));
        mHostStartGameButton.setOnClickListener(v -> hostStartGame());
        mHostStartGameButton.setVisibility(View.GONE);
        final LinearLayout.LayoutParams hgParams = matchWrap();
        hgParams.height = dp(54);
        hgParams.topMargin = dp(10);
        mHostPanel.addView(mHostStartGameButton, hgParams);

        // ---- Join panel ----
        mJoinPanel = new LinearLayout(requireContext());
        mJoinPanel.setOrientation(LinearLayout.VERTICAL);
        mJoinPanel.setPadding(0, dp(10), 0, 0);
        mJoinPanel.setVisibility(View.GONE);
        root.addView(mJoinPanel, matchWrap());

        mJoinPanel.addView(makeBackLink(), matchWrap());

        mJoinChecks = new LinearLayout(requireContext());
        mJoinChecks.setOrientation(LinearLayout.VERTICAL);
        mJoinPanel.addView(mJoinChecks, matchWrap());

        mScanQrButton = makeColoredButton("📷 اسکن کد QR بازیکن ۱", Color.rgb(28, 138, 200));
        mScanQrButton.setOnClickListener(v -> ensureCameraPermission());
        final LinearLayout.LayoutParams sqParams = matchWrap();
        sqParams.height = dp(56);
        sqParams.topMargin = dp(10);
        mJoinPanel.addView(mScanQrButton, sqParams);

        mScannerView = new TextureView(requireContext());
        mScannerView.setVisibility(View.GONE);
        final LinearLayout.LayoutParams svParams = matchWrap();
        svParams.height = dp(240);
        svParams.topMargin = dp(10);
        mJoinPanel.addView(mScannerView, svParams);
        mScannerView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                if (!mScanning)
                    return;
                ensureScannerThread();
                if (mScannerHandler != null)
                    mScannerHandler.post(() -> openCameraOn(surface));
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                releaseCameraNow();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {
            }
        });

        mCancelScanButton = makeOutlineButton("لغو اسکن");
        mCancelScanButton.setOnClickListener(v -> {
            stopScanner();
            mStatusText.setText("اسکن لغو شد.");
        });
        mCancelScanButton.setVisibility(View.GONE);
        final LinearLayout.LayoutParams csParams = wrapWrap();
        csParams.topMargin = dp(8);
        csParams.gravity = Gravity.CENTER_HORIZONTAL;
        mJoinPanel.addView(mCancelScanButton, csParams);

        mJoinManualToggle = makeSmallLink("ورود دستی آدرس IP");
        mJoinManualToggle.setOnClickListener(v -> {
            final boolean show = mJoinManualRow.getVisibility() != View.VISIBLE;
            mJoinManualRow.setVisibility(show ? View.VISIBLE : View.GONE);
        });
        mJoinPanel.addView(mJoinManualToggle, matchWrap());

        mJoinManualRow = new LinearLayout(requireContext());
        mJoinManualRow.setOrientation(LinearLayout.VERTICAL);
        mJoinManualRow.setVisibility(View.GONE);
        mJoinPanel.addView(mJoinManualRow, matchWrap());

        mJoinManualRow.addView(makeLabel("آدرس IP میزبان"), matchWrap());
        mJoinAddressText = makeTextField("مثلاً 192.168.1.10");
        mJoinAddressText.setInputType(InputType.TYPE_CLASS_PHONE);
        mJoinManualRow.addView(mJoinAddressText, matchWrap());

        mJoinConnectButton = makeButton("اتصال به میزبان");
        mJoinConnectButton.setOnClickListener(v -> {
            final int p = prefPort();
            connectAsGuest(textOr(mJoinAddressText, ""), p);
        });
        final LinearLayout.LayoutParams jcParams = matchWrap();
        jcParams.height = dp(48);
        jcParams.topMargin = dp(8);
        mJoinManualRow.addView(mJoinConnectButton, jcParams);

        // ---- Manual panel ----
        mManualPanel = new LinearLayout(requireContext());
        mManualPanel.setOrientation(LinearLayout.VERTICAL);
        mManualPanel.setPadding(0, dp(10), 0, 0);
        mManualPanel.setVisibility(View.GONE);
        root.addView(mManualPanel, matchWrap());

        mManualPanel.addView(makeBackLink(), matchWrap());

        mManualPanel.addView(makeLabel("نام شما"), matchWrap());
        mNicknameText = makeTextField("مثلاً علی");
        mManualPanel.addView(mNicknameText, matchWrap());

        final RadioGroup modeGroup = new RadioGroup(requireContext());
        modeGroup.setOrientation(RadioGroup.HORIZONTAL);
        mHostRadio = new RadioButton(requireContext());
        mHostRadio.setText("میزبانی (بازیکن اول)");
        mHostRadio.setTextColor(Color.WHITE);
        mJoinRadio = new RadioButton(requireContext());
        mJoinRadio.setText("پیوستن (بازیکن دوم)");
        mJoinRadio.setTextColor(Color.WHITE);
        modeGroup.addView(mHostRadio);
        modeGroup.addView(mJoinRadio);
        mHostRadio.setChecked(true);
        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (mManualAddressRow != null)
                mManualAddressRow.setVisibility(mJoinRadio.isChecked() ? View.VISIBLE : View.GONE);
        });
        mManualPanel.addView(modeGroup, matchWrap());

        mManualAddressRow = new LinearLayout(requireContext());
        mManualAddressRow.setOrientation(LinearLayout.VERTICAL);
        mManualAddressRow.setVisibility(View.GONE);
        mManualPanel.addView(mManualAddressRow, matchWrap());
        mManualAddressRow.addView(makeLabel("آدرس IP میزبان"), matchWrap());
        mAddressText = makeTextField("مثلاً 192.168.1.10");
        mAddressText.setInputType(InputType.TYPE_CLASS_PHONE);
        mManualAddressRow.addView(mAddressText, matchWrap());

        mManualPanel.addView(makeLabel("پورت (هر دو طرف یکسان)"), matchWrap());
        mPortText = makeTextField(String.valueOf(DEFAULT_PORT));
        mPortText.setInputType(InputType.TYPE_CLASS_NUMBER);
        mPortText.setText(String.valueOf(DEFAULT_PORT));
        mManualPanel.addView(mPortText, matchWrap());

        mManualPanel.addView(makeLabel("رمز جلسه (اختیاری)"), matchWrap());
        mPasswordText = makeTextField("");
        mManualPanel.addView(mPasswordText, matchWrap());

        mManualGoButton = makeButton("شروع");
        mManualGoButton.setOnClickListener(v -> {
            if (mJoinRadio.isChecked())
                connectAsGuest(textOr(mAddressText, ""), prefPort());
            else
                startLobbyHost();
        });
        final LinearLayout.LayoutParams mgParams = matchWrap();
        mgParams.height = dp(50);
        mgParams.topMargin = dp(12);
        mManualPanel.addView(mManualGoButton, mgParams);

        // QR invite display (host)
        mQrLabel = new TextView(requireContext());
        mQrLabel.setTextSize(13);
        mQrLabel.setTextColor(Color.argb(220, 190, 190, 200));
        mQrLabel.setGravity(Gravity.CENTER);
        mQrLabel.setPadding(0, dp(10), 0, dp(2));
        mQrLabel.setVisibility(View.GONE);
        root.addView(mQrLabel, matchWrap());

        mQrImage = new ImageView(requireContext());
        mQrImage.setBackgroundColor(Color.WHITE);
        mQrImage.setPadding(dp(8), dp(8), dp(8), dp(8));
        mQrImage.setVisibility(View.GONE);
        root.addView(mQrImage, wrapWrap());

        // Done button
        final Button doneButton = makeButton("بستن");
        doneButton.setOnClickListener(v -> dismiss());
        final LinearLayout.LayoutParams doneParams = matchWrap();
        doneParams.height = dp(48);
        doneParams.topMargin = dp(14);
        root.addView(doneButton, doneParams);

        // Back key closes the lobby.
        scroll.setFocusableInTouchMode(true);
        scroll.requestFocus();
        scroll.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                dismiss();
                return true;
            }
            return false;
        });

        // Restore previous values.
        restorePrefs();

        NetplayUiKit.setFontDeep(root);
        return scroll;
    }

    private View makeBackLink() {
        final TextView back = new TextView(requireContext());
        back.setText("‹ بازگشت به انتخاب نقش");
        back.setTextSize(13);
        back.setTextColor(Color.argb(200, 150, 170, 220));
        back.setPadding(0, dp(4), 0, dp(8));
        back.setOnClickListener(v -> setMode(MODE_SELECT));
        return back;
    }

    private boolean ensureScannerThread() {
        if (mScannerThread != null)
            return true;
        try {
            mScannerThread = new HandlerThread("QrScanThreadLobby");
            mScannerThread.start();
            mScannerHandler = new Handler(mScannerThread.getLooper());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Small UI helpers
    //////////////////////////////////////////////////////////////////////////

    private TextView makeLabel(String text) {
        final TextView label = new TextView(requireContext());
        label.setText(text);
        label.setTextSize(13);
        label.setTextColor(Color.argb(220, 190, 190, 200));
        label.setPadding(0, dp(10), 0, dp(2));
        return label;
    }

    private EditText makeTextField(String hint) {
        final EditText edit = new EditText(requireContext());
        edit.setHint(hint);
        edit.setTextColor(Color.WHITE);
        edit.setHintTextColor(Color.argb(160, 170, 170, 180));
        edit.setTextSize(15);
        edit.setSingleLine(true);
        edit.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(60, 255, 255, 255));
        bg.setCornerRadius(dp(10));
        edit.setBackground(bg);
        return edit;
    }

    private Button makeButton(String text) {
        final Button button = new Button(requireContext());
        button.setText(text);
        button.setTypeface(NetplayUiKit.font(requireContext(),"Bold"));
        button.setBackgroundTintList(null);button.setStateListAnimator(null);
        button.setTextColor(Color.BLACK);
        button.setTextSize(15);
        button.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xffffb558);
        bg.setCornerRadius(dp(24));
        button.setBackground(bg);
        return button;
    }

    private Button makeColoredButton(String text, int color) {
        final Button button = new Button(requireContext());
        button.setText(text);
        button.setTypeface(NetplayUiKit.font(requireContext(),"Bold"));
        button.setBackgroundTintList(null);button.setStateListAnimator(null);
        button.setTextColor(Color.WHITE);
        button.setTextSize(16);
        button.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(16));
        button.setBackground(bg);
        return button;
    }

    private Button makeOutlineButton(String text) {
        final Button button = new Button(requireContext());
        button.setText(text);
        button.setTypeface(NetplayUiKit.font(requireContext(),"Bold"));
        button.setBackgroundTintList(null);button.setStateListAnimator(null);
        button.setTextColor(Color.argb(255, 210, 210, 220));
        button.setTextSize(13);
        button.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(40, 255, 255, 255));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.argb(120, 170, 170, 190));
        button.setBackground(bg);
        button.setPadding(dp(14), dp(6), dp(14), dp(6));
        return button;
    }

    private Button makeAccentOutlineButton(String text) {
        final Button button = new Button(requireContext());
        button.setText(text);
        button.setTypeface(NetplayUiKit.font(requireContext(),"Bold"));
        button.setBackgroundTintList(null);button.setStateListAnimator(null);
        button.setTextColor(Color.argb(255, 255, 170, 70));
        button.setTextSize(14);
        button.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(30, 255, 170, 70));
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), Color.argb(200, 255, 170, 70));
        button.setBackground(bg);
        return button;
    }

    private TextView makeSmallLink(String text) {
        final TextView tv = new TextView(requireContext());
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(Color.argb(200, 150, 170, 220));
        tv.setPadding(0, dp(10), 0, dp(2));
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String textOr(EditText edit, String fallback) {
        final String text = edit.getText().toString().trim();
        return text.isEmpty() ? fallback : text;
    }

    private static int parsePort(EditText edit) {
        try {
            return Integer.parseInt(toAsciiDigits(edit.getText().toString().trim()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Converts Persian (۰-۹) and Arabic (٠-٩) digits to ASCII. */
    private static String toAsciiDigits(String s) {
        if (s == null)
            return null;
        final StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x06F0 && c <= 0x06F9)
                c = (char) ('0' + (c - 0x06F0));
            else if (c >= 0x0660 && c <= 0x0669)
                c = (char) ('0' + (c - 0x0660));
            b.append(c);
        }
        return b.toString();
    }

    //////////////////////////////////////////////////////////////////////////
    // Preference persistence (shared keys with the in-game dialog)
    //////////////////////////////////////////////////////////////////////////

    private String prefString(String key, String fallback) {
        try {
            final String v = requireContext().getSharedPreferences(PREFS_NAME, 0).getString(key, fallback);
            return (v == null || v.isEmpty()) ? fallback : v;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private int prefInt(String key, int fallback) {
        try {
            return requireContext().getSharedPreferences(PREFS_NAME, 0).getInt(key, fallback);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private int prefPort() {
        try {
            final String v = toAsciiDigits(requireContext().getSharedPreferences(PREFS_NAME, 0)
                    .getString("port", String.valueOf(DEFAULT_PORT)));
            return Integer.parseInt(v == null || v.isEmpty() ? String.valueOf(DEFAULT_PORT) : v);
        } catch (Throwable t) {
            return DEFAULT_PORT;
        }
    }

    private void savePrefs() {
        try {
            requireContext().getSharedPreferences(PREFS_NAME, 0).edit()
                    .putString("nickname", textOr(mNicknameText, ""))
                    .putString("address", textOr(mAddressText, ""))
                    .putString("port", textOr(mPortText, String.valueOf(DEFAULT_PORT)))
                    .putString("pass", textOr(mPasswordText, ""))
                    .putBoolean("join", mJoinRadio.isChecked())
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private void restorePrefs() {
        try {
            final SharedPreferences prefs =
                    requireContext().getSharedPreferences(PREFS_NAME, 0);
            final String nickname = prefs.getString("nickname", "");
            if (nickname != null && !nickname.isEmpty())
                mNicknameText.setText(nickname);
            final String address = prefs.getString("address", "");
            if (address != null && !address.isEmpty())
                mAddressText.setText(address);
            final String port = prefs.getString("port", "");
            if (port != null && !port.isEmpty())
                mPortText.setText(port);
            if (prefs.getBoolean("join", false))
                mJoinRadio.setChecked(true);
            mManualAddressRow.setVisibility(mJoinRadio.isChecked() ? View.VISIBLE : View.GONE);
        } catch (Throwable ignored) {
        }
    }
}
