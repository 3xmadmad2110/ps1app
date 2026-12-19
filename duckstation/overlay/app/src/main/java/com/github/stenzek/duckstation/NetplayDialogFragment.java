package com.github.stenzek.duckstation;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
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
import android.text.InputType;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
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

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.EnumMap;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PS1App: rollback netplay dialog, ShareIt-style (v2).
 *
 * Flow: two big buttons ("Player 1 / host", "Player 2 / guest") plus a
 * differently-colored "manual setup" button. Selecting player 1/2 runs
 * ShareIt-like automatic checks (VPN on? Wi-Fi/hotspot off? mobile data?
 * camera permission?) with one-tap fixes, then guides both users onto a
 * shared network. The host shows a QR invite; the guest scans it in-dialog
 * and joins automatically.
 */
public class NetplayDialogFragment extends DialogFragment {

    // Session state codes; must match Netplay::SessionState (netplay_packets.h).
    private static final int STATE_INACTIVE = 0;
    private static final int STATE_INITIALIZING = 1;
    private static final int STATE_CONNECTING = 2;
    private static final int STATE_RESETTING = 3;
    private static final int STATE_RUNNING = 4;
    private static final int STATE_CLOSING = 5;

    private static final String PREFS_NAME = "NetplaySettings";
    private static final int DEFAULT_PORT = 8123;
    private static final int PERM_CAMERA = 1001;
    private static final int PERM_LOCATION = 1002;

    private static final int MODE_SELECT = 0;
    private static final int MODE_HOST = 1;
    private static final int MODE_JOIN = 2;
    private static final int MODE_MANUAL = 3;

    private Handler mStatusHandler;
    private Runnable mStatusPoller;

    // Common
    private TextView mStatusText;
    private Button mCloseSessionButton;
    private ScrollView mScroll;

    // Mode-select panel
    private LinearLayout mModePanel;

    // Host panel
    private LinearLayout mHostPanel;
    private LinearLayout mHostChecks;
    private TextView mHostIpText;
    private Button mHostStartButton;

    // Join panel
    private LinearLayout mJoinPanel;
    private LinearLayout mJoinChecks;
    private Button mScanQrButton;
    private TextureView mScannerView;
    private Button mCancelScanButton;
    private TextView mJoinManualToggle;
    private LinearLayout mJoinManualRow;
    private EditText mJoinAddressText;
    private Button mJoinStartButton;

    // Manual panel
    private LinearLayout mManualPanel;
    private RadioButton mHostRadio;
    private RadioButton mJoinRadio;
    private EditText mNicknameText;
    private LinearLayout mManualAddressRow;
    private EditText mAddressText;
    private EditText mPortText;
    private EditText mPasswordText;
    private Spinner mDelaySpinner;
    private Button mManualStartButton;

    // QR invite display (host)
    private ImageView mQrImage;
    private TextView mQrLabel;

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
        startStatusPolling();
        maybeRestoreQrForActiveSession();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        stopStatusPolling();
        stopScanner();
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
        resumeGame();
    }

    private void resumeGame() {
        if (getActivity() instanceof EmulationActivity)
            ((EmulationActivity) getActivity()).onNetplayDialogClosed();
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
    // Status polling
    //////////////////////////////////////////////////////////////////////////

    private void startStatusPolling() {
        mStatusHandler = new Handler(Looper.getMainLooper());
        mStatusPoller = new Runnable() {
            @Override
            public void run() {
                if (getView() == null)
                    return;
                updateStatusText();
                mStatusHandler.postDelayed(this, 500);
            }
        };
        mStatusPoller.run();
    }

    private void stopStatusPolling() {
        if (mStatusHandler != null && mStatusPoller != null)
            mStatusHandler.removeCallbacks(mStatusPoller);
    }

    private void updateStatusText() {
        if (mStatusText == null)
            return;

        final AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi == null)
            return;

        final boolean active = hi.netplayIsActive();
        mCloseSessionButton.setVisibility(active ? View.VISIBLE : View.GONE);
        mHostStartButton.setVisibility(active ? View.GONE : View.VISIBLE);
        mJoinStartButton.setVisibility(active ? View.GONE : View.VISIBLE);
        mManualStartButton.setVisibility(active ? View.GONE : View.VISIBLE);

        final String stateStr;
        if (!active) {
            stateStr = "وضعیت: غیرفعال";
        } else {
            switch (hi.netplayGetSessionState()) {
                case STATE_INITIALIZING:
                    stateStr = "وضعیت: در حال آماده‌سازی…";
                    break;
                case STATE_CONNECTING:
                    stateStr = "وضعیت: در حال اتصال به میزبان…";
                    break;
                case STATE_RESETTING:
                    stateStr = "وضعیت: در حال همگام‌سازی…";
                    break;
                case STATE_RUNNING: {
                    final int players = hi.netplayGetConnectedPlayerCount();
                    final int ping = hi.netplayGetPing();
                    stateStr = String.format(Locale.US, "وضعیت: در حال بازی — بازیکن‌ها: %d — پینگ: %dms", players, ping);
                    break;
                }
                case STATE_CLOSING:
                    stateStr = "وضعیت: در حال بستن جلسه…";
                    break;
                default:
                    stateStr = "وضعیت: نامشخص";
                    break;
            }
        }

        mStatusText.setText(stateStr);
    }

    //////////////////////////////////////////////////////////////////////////
    // Mode switching (player1 / player2 / manual)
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

    private void maybeRestoreQrForActiveSession() {
        try {
            final AndroidHostInterface hi = AndroidHostInterface.getInstance();
            if (hi == null || !hi.netplayIsActive())
                return;
            final SharedPreferences p = requireContext().getSharedPreferences(PREFS_NAME, 0);
            if (p.getBoolean("join", false))
                return;
            final String ip = getQrInviteIp();
            if (ip != null)
                showQrCode(ip, prefPort(), prefString("nickname", "بازیکن۱"), prefString("pass", ""));
        } catch (Throwable ignored) {
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Session actions
    //////////////////////////////////////////////////////////////////////////

    private int mMode = MODE_SELECT;

    private void startHost() {
        final AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi == null || !AndroidHostInterface.hasInstanceAndEmulationThreadIsRunning()) {
            mStatusText.setText("اول بازی را اجرا کنید.");
            return;
        }

        final boolean manual = (mMode == MODE_MANUAL);
        final String nickname = manual ? textOr(mNicknameText, "بازیکن۱") : prefString("nickname", "بازیکن۱");
        final String password = manual ? textOr(mPasswordText, "") : prefString("pass", "");
        final int port = manual ? parsePort(mPortText) : prefPort();
        if (port <= 0) {
            if (manual)
                mPortText.setError("پورت نامعتبر است");
            else
                mStatusText.setText("پورت نامعتبر است — از «تنظیم دستی» اصلاحش کن.");
            return;
        }
        final int inputDelay = manual ? mDelaySpinner.getSelectedItemPosition() : prefInt("delay", 1);

        mStatusText.setText("در حال آماده‌سازی جلسه…");
        final int fPort = port;
        final String fNick = nickname;
        final String fPass = password;
        new Thread(() -> {
            NetplayAutoStart.setRoleLabel("میزبان");
            final boolean ok = hi.netplayHostSession(fNick, fPort, fPass, inputDelay);
            final String myIp = getActiveIpAddress();
            String qrIp = myIp;
            // BlueStacks NAT: each instance has 10.0.2.15; other instances reach
            // this PC as 10.0.2.2 (where the UDP relay listens).
            if (qrIp != null && qrIp.startsWith("10.0.2."))
                qrIp = "10.0.2.2";
            final String fQrIp = qrIp;
            if (getActivity() == null)
                return;
            getActivity().runOnUiThread(() -> {
                if (!ok) {
                    mStatusText.setText("شروع جلسه ناموفق بود. بازی باید در حال اجرا باشد.");
                    return;
                }
                if (fQrIp != null) {
                    showQrCode(fQrIp, fPort, fNick, fPass);
                    mStatusText.setText("جلسه فعال است — کد QR را به بازیکن دو نشان بده 📱");
                } else {
                    mStatusText.setText("جلسه فعال است، اما آدرس IP پیدا نشد.");
                }
            });
        }, "NetplayHost").start();
        savePrefs();
    }

    private void startJoin(final String address) {
        final AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi == null || !AndroidHostInterface.hasInstanceAndEmulationThreadIsRunning()) {
            mStatusText.setText("اول بازی را اجرا کنید.");
            return;
        }
        if (address == null || address.trim().isEmpty()) {
            mStatusText.setText("آدرس میزبان را وارد کنید یا کد QR را اسکن کنید.");
            return;
        }

        final boolean manual = (mMode == MODE_MANUAL);
        final String nickname = manual ? textOr(mNicknameText, "بازیکن۲") : prefString("nickname", "بازیکن۲");
        final String password = manual ? textOr(mPasswordText, "") : prefString("pass", "");
        final int port = manual ? parsePort(mPortText) : prefPort();
        if (port <= 0) {
            mStatusText.setText("پورت نامعتبر است.");
            return;
        }
        final int inputDelay = manual ? mDelaySpinner.getSelectedItemPosition() : prefInt("delay", 1);

        final String addr = toAsciiDigits(address.trim());
        mStatusText.setText("در حال اتصال به " + addr + "…");
        new Thread(() -> {
            NetplayAutoStart.setRoleLabel("مهمان");
            final boolean ok = hi.netplayJoinSession(nickname, addr, port, password, inputDelay, false);
            if (getActivity() == null)
                return;
            getActivity().runOnUiThread(() -> {
                if (!ok)
                    mStatusText.setText("اتصال ناموفق بود. بازیکن یک باید «شروع جلسه» را زده باشد.");
            });
        }, "NetplayJoin").start();
        savePrefs();
    }

    private void closeSession() {
        if (getActivity() instanceof EmulationActivity &&
                ((EmulationActivity)getActivity()).isOnlineGame()) {
            getActivity().finish();
            return;
        }
        final AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi != null)
            hi.netplayCloseSession();
        mStatusText.setText("در حال بستن جلسه…");
        if (mQrImage != null) {
            mQrImage.setVisibility(View.GONE);
            mQrLabel.setVisibility(View.GONE);
        }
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
            mHostIpText.setText("آدرس IP پیدا نشد");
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
            mHostIpText.setText("آدرس تو: " + ip);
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
                        if (st == 12 || st == 13) // ENABLING / ENABLED
                            return true;
                    }
                } catch (Throwable ignored) {
                }
            }
            // Heuristic: default Android hotspot subnet.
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
    // QR scanner (in-dialog, camera1 + zxing core)
    //////////////////////////////////////////////////////////////////////////

    private void startScanner() {
        if (mScanning)
            return;
        if (mScannerView == null)
            return;
        if (mScannerThread == null) {
            mScannerThread = new HandlerThread("QrScanThread");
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
            mQrLabel.setText("کد دعوت بازیکن یک (بازیکن دو این را اسکن کند):\nIP: " + ip + " — پورت: " + port);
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
        mJoinAddressText.setText(ip);
        mAddressText.setText(ip);
        if (port != null && !port.isEmpty())
            mPortText.setText(toAsciiDigits(port));
        if (nick != null && !nick.isEmpty())
            mNicknameText.setText(nick);
        if (pass != null && !pass.isEmpty())
            mPasswordText.setText(pass);
        savePrefs();
        mStatusText.setText("میزبان پیدا شد! در حال اتصال خودکار…");
        startJoin(ip);
    }

    private void postMain(Runnable r) {
        new Handler(Looper.getMainLooper()).post(r);
    }

    //////////////////////////////////////////////////////////////////////////
    // UI construction (programmatic, so no layout resources are needed)
    //////////////////////////////////////////////////////////////////////////

    private View buildUi() {
        final ScrollView scroll = new ScrollView(requireContext());
        mScroll = scroll;
        scroll.setBackgroundColor(Color.argb(235, 16, 14, 24));
        scroll.setFillViewport(true);

        final LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(18), dp(24), dp(24));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Title
        final TextView title = new TextView(requireContext());
        title.setText("بازی شبکه‌ای (دو نفره)");
        title.setTextSize(20);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        root.addView(title, matchWrap());

        // Status line
        mStatusText = new TextView(requireContext());
        mStatusText.setText("وضعیت: غیرفعال");
        mStatusText.setTextSize(14);
        mStatusText.setTextColor(Color.argb(255, 130, 220, 160));
        mStatusText.setGravity(Gravity.CENTER);
        mStatusText.setPadding(0, dp(8), 0, dp(4));
        root.addView(mStatusText, matchWrap());

        // Close session button
        mCloseSessionButton = makeButton("پایان جلسه");
        mCloseSessionButton.setOnClickListener(v -> closeSession());
        mCloseSessionButton.setVisibility(View.GONE);
        final LinearLayout.LayoutParams closeParams = matchWrap();
        closeParams.height = dp(44);
        closeParams.topMargin = dp(6);
        root.addView(mCloseSessionButton, closeParams);

        // ---- Mode select panel ----
        mModePanel = new LinearLayout(requireContext());
        mModePanel.setOrientation(LinearLayout.VERTICAL);
        mModePanel.setPadding(0, dp(10), 0, 0);
        root.addView(mModePanel, matchWrap());

        final TextView pickText = new TextView(requireContext());
        pickText.setText("نقشت چیه؟ (مثل شیرایت: هر دو نفر یکی را انتخاب کنند)");
        pickText.setTextSize(13);
        pickText.setTextColor(Color.argb(220, 200, 200, 210));
        mModePanel.addView(pickText, matchWrap());

        final Button p1 = makeColoredButton("🎮 بازیکن ۱ (میزبان)", Color.rgb(58, 168, 92));
        p1.setOnClickListener(v -> setMode(MODE_HOST));
        final LinearLayout.LayoutParams p1p = matchWrap();
        p1p.height = dp(56);
        p1p.topMargin = dp(10);
        mModePanel.addView(p1, p1p);

        final Button p2 = makeColoredButton("📱 بازیکن ۲ (مهمان)", Color.rgb(28, 138, 200));
        p2.setOnClickListener(v -> setMode(MODE_JOIN));
        final LinearLayout.LayoutParams p2p = matchWrap();
        p2p.height = dp(56);
        p2p.topMargin = dp(10);
        mModePanel.addView(p2, p2p);

        final Button manual = makeAccentOutlineButton("⚙️ تنظیم دستی (پیشرفته)");
        manual.setOnClickListener(v -> setMode(MODE_MANUAL));
        final LinearLayout.LayoutParams mp = matchWrap();
        mp.height = dp(44);
        mp.topMargin = dp(14);
        mModePanel.addView(manual, mp);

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

        mHostIpText = new TextView(requireContext());
        mHostIpText.setText("");
        mHostIpText.setTextSize(15);
        mHostIpText.setTextColor(Color.argb(255, 255, 200, 60));
        mHostIpText.setPadding(0, dp(8), 0, dp(4));
        mHostPanel.addView(mHostIpText, matchWrap());

        mHostStartButton = makeButton("شروع جلسه");
        mHostStartButton.setOnClickListener(v -> startHost());
        final LinearLayout.LayoutParams hsParams = matchWrap();
        hsParams.height = dp(50);
        hsParams.topMargin = dp(10);
        mHostPanel.addView(mHostStartButton, hsParams);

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

        mJoinStartButton = makeButton("اتصال");
        mJoinStartButton.setOnClickListener(v -> startJoin(textOr(mJoinAddressText, "")));
        final LinearLayout.LayoutParams jsParams = matchWrap();
        jsParams.height = dp(48);
        jsParams.topMargin = dp(8);
        mJoinManualRow.addView(mJoinStartButton, jsParams);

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

        mManualPanel.addView(makeLabel("تاخیر ورودی (۰ شبکه سریع، ۱-۲ وای‌فای شلوغ)"), matchWrap());
        mDelaySpinner = new Spinner(requireContext());
        ArrayAdapter<String> delayAdapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, new String[]{"۰ فریم", "۱ فریم", "۲ فریم"});
        delayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mDelaySpinner.setAdapter(delayAdapter);
        mDelaySpinner.setSelection(1);
        mManualPanel.addView(mDelaySpinner, matchWrap());

        mManualStartButton = makeButton("شروع جلسه");
        mManualStartButton.setOnClickListener(v -> {
            if (mJoinRadio.isChecked())
                startJoin(textOr(mAddressText, ""));
            else
                startHost();
        });
        final LinearLayout.LayoutParams msParams = matchWrap();
        msParams.height = dp(50);
        msParams.topMargin = dp(12);
        mManualPanel.addView(mManualStartButton, msParams);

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
        final Button doneButton = makeButton("بستن پنجره");
        doneButton.setOnClickListener(v -> {
            dismiss();
            resumeGame();
        });
        final LinearLayout.LayoutParams doneParams = matchWrap();
        doneParams.height = dp(48);
        doneParams.topMargin = dp(14);
        root.addView(doneButton, doneParams);

        // Back button also resumes the game.
        scroll.setFocusableInTouchMode(true);
        scroll.requestFocus();
        scroll.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                dismiss();
                resumeGame();
                return true;
            }
            return false;
        });

        // Restore previous values.
        restorePrefs();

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
            mScannerThread = new HandlerThread("QrScanThread");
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
        button.setTextColor(Color.BLACK);
        button.setTextSize(15);
        button.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(255, 255, 200, 60));
        bg.setCornerRadius(dp(24));
        button.setBackground(bg);
        return button;
    }

    private Button makeColoredButton(String text, int color) {
        final Button button = new Button(requireContext());
        button.setText(text);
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
    // Preference persistence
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
                    .putInt("delay", mDelaySpinner.getSelectedItemPosition())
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
            mDelaySpinner.setSelection(prefs.getInt("delay", 1));
            mManualAddressRow.setVisibility(mJoinRadio.isChecked() ? View.VISIBLE : View.GONE);
        } catch (Throwable ignored) {
        }
    }
}
