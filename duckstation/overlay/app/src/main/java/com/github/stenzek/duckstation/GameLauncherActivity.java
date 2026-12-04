package com.github.stenzek.duckstation;

import android.Manifest;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ArgbEvaluator;
import android.animation.Keyframe;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.preference.PreferenceManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * نقطهٔ ورود بستهٔ بازی: دیتا و بایوس را دریافت میکند، آنها را نصب میکند،
 * ایمج دیسک را آماده میسازد و سپس شبیهساز را اجرا میکند. تمام رابط کاربری
 * صرفنظر از زبان دستگاه فارسی است.
 */
public class GameLauncherActivity extends AppCompatActivity {
    private static final int REQUEST_STORAGE = 1;
    private static final int REQUEST_NOTIFICATIONS = 4;
    private static final String POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";
    private static final String BIOS_URL =
            "https://github.com/3xmadmad2110/ps1app/releases/download/share-bios/bios-pack.zip";
    // قفل برنامه فقط با نگه‌داشتن طولانی دکمهٔ کافه بازار و رمز صحیح، آن هم
    // به‌صورت محلی روی همین نصب باز می‌شود؛ فایل APK همچنان قفل‌شده می‌ماند.
    private static final String KEY_APP_LOCK_DEVICE_BYPASS = "ps1_app_lock_device_bypass";
    private static final String KEY_UPDATE_PROMPTED_VERSION = "ps1_update_prompted_version";
    private static final String TAG = "PS1Launcher";
    private static final String APP_LOCK_DEVICE_PASSWORD = "2110";
    private static final long APP_LOCK_UNLOCK_HOLD_MS = 10000L;
    private static final int[] GFX_RESOLUTION_SCALE = {1, 2, 3};
    private static final String[] GFX_MSAA = {"1", "2", "4"};
    private static final String[] GFX_TEXTURE_FILTER =
            {"Nearest", "Bilinear", "JINC2"};
    private static final String[] GFX_DOWNSAMPLE_MODE =
            {"Disabled", "Disabled", "Disabled"};
    private static final boolean[] GFX_TRUE_COLOR = {false, false, true};
    private static final boolean[] GFX_SCALED_DITHERING = {false, true, true};
    private static final boolean[] GFX_WIDESCREEN_HACK = {false, false, true};
    private static final boolean[] GFX_CHROMA_SMOOTHING = {false, false, true};
    private static final boolean[] GFX_LINEAR_FILTERING = {false, true, true};
    private static final boolean[] GFX_PGXP = {false, false, false};
    private static final float PANEL_UP_DP = -125f;

    // نمای اصلی
    private ImageView coverView;
    private TextView gameNameView;
    private Button playButton;
    private Button downloadButton;
    private Button settingsButton;
    private ImageButton burgerButton;
    private View drawerScrim;
    private LinearLayout drawerView;
    private LinearLayout panelView;
    private LinearLayout stackView;
    private LinearLayout suggestView;
    private LinearLayout suggestRow;
    private LinearLayout brandFooterView;
    private TextView[] footerWords;
    private FrameLayout sparksHost;
    private View blob1;
    private View blob2;
    private View blob3;

    // صفحهها و پنجرهها
    private FrameLayout detailView;
    private ImageView detailCover;
    private TextView detailTitle;
    private TextView[] detailMetas;
    private TextView detailDesc;
    private Button detailBazaar;
    private String detailBazaarUrl;
    private FrameLayout storeView;
    private GridLayout storeGrid;
    private TextView storeEmpty;
    private Button storeRetry;
    private FrameLayout requestView;
    private FrameLayout contactView;
    private View sheetScrim;
    private LinearLayout sheetView;
    private View settingsScrim;
    private LinearLayout settingsView;
    private View rateScrim;
    private LinearLayout rateBox;
    private FrameLayout exitView;
    private TextView toastView;

    // پنجرهٔ دانلود
    private TextView dlgStatus;
    private TextView dlgPercent;
    private TextView dlgDetail;
    private TextView dlgFile;
    private ProgressBar dlgProgress;
    private Button dlgPause;
    private Button dlgCancel;
    private Button dlgPlay;
    private TextView[] sheetWords;

    // امتیازدهی
    private TextView[] stars;
    private TextView rateHint;
    private Button rateGo;
    private ImageButton updateButton;
    private TextView menuVersionView;
    private int latestVersionCode;
    private String latestApkUrl = "";
    private boolean updatePromptShown;

    // تنظیمات گرافیک
    private Button[] graphicsButtons;

    // دادههای بازیها
    // فهرست واقعی بازی‌های منتشرشده از سایت/پنل
    private final List<StoreGame> storeGames = new ArrayList<>();
    private boolean storeLoading;
    private boolean storeLoadFailed;

    // وضعیت دانلود
    private String currentStatus = "";
    private String currentDetail = "";
    private int currentPercent = 0;
    private boolean currentIndeterminate = false;
    private boolean downloadEnabled = true;
    private boolean playEnabled = false;
    private boolean pauseEnabled = false;
    private boolean cancelEnabled = false;
    private String currentPhase;
    private String currentFile;

    private DownloadTask obbDownloader;
    private DownloadTask biosDownloader;
    private DownloadTask activeDownloader;
    private boolean busy;
    private boolean launching;
    private boolean menuOpen;
    private boolean notificationPermissionRequested;
    private boolean pendingDownloadStart;

    private final Handler handler = new Handler();
    private final List<Spark> sparks = new ArrayList<>();
    private final List<Animator> ambientAnimators = new ArrayList<>();
    private final List<Animator> wordAnimators = new ArrayList<>();
    private Runnable toastRunnable;
    private Runnable exitCloseRunnable;
    private static final class Spark {
        final View view;
        final boolean extra;
        final long delay;
        Animator animator;

        Spark(View view, boolean extra, long delay) {
            this.view = view;
            this.extra = extra;
            this.delay = delay;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // زبان شبیهساز قبل از باز شدن هر صفحهای روی فارسی ثابت میشود.
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit().putString("Main/Language", "fa-IR").apply();
        SiteConfig.refresh(this);
        SiteConfig.refreshGameConfig(this, getString(R.string.ps1_game_slug));
        if (isAppLockedToBazaar() && !isInstalledFromBazaar() && !isDeviceUnlocked()) {
            showBazaarLockDialog();
            return;
        }
        launchMain();
    }

    /** Interface setup is separate so a device-local unlock can enter without recreating the activity. */
    private void launchMain() {
        setContentView(R.layout.activity_game_launcher);

        bindViews();
        gameNameView.setText(BuildConfig.GAME_NAME);
        setStatus(getString(R.string.ps1_status_need_data));

        setupLauncherButtons();
        setupMenu();
        setupOverlays();
        setupRating();
        setupUpdateCheck();
        loadStoreGames();
        setupSparks();
        setupAmbientAnimations();
        startWordAnimations(footerWords);
        startWordAnimations(sheetWords);
        int graphicsMode = loadGraphicsSelection();
        applyGraphicsPreset(graphicsMode);
        applyGraphicsSelection(graphicsMode);

        if (hasStoragePermissions()) {
            prepare();
        } else {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQUEST_STORAGE);
        }
    }

    private boolean isAppLockedToBazaar() {
        try {
            return getResources().getBoolean(R.bool.ps1_app_lock);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isInstalledFromBazaar() {
        try {
            String installer = getPackageManager().getInstallerPackageName(getPackageName());
            return "com.farsitel.bazaar".equals(installer);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isDeviceUnlocked() {
        return PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(KEY_APP_LOCK_DEVICE_BYPASS, false);
    }

    private void showBazaarLockDialog() {
        String site = SiteConfig.siteUrl(this);
        if (site == null || site.trim().isEmpty()) site = "https://farsipsx.ir";
        final String siteUrl = site.trim();
        final String bazaarUrl = SiteConfig.gameBazaarUrl(this);
        final boolean[] unlockTriggered = {false};
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("قفل برنامه")
                .setMessage("لطفاً برای حمایت از ما، این بازی را از کافه بازار دانلود کنید.")
                .setCancelable(false)
                .setPositiveButton("دانلود از کافه بازار", null)
                .setNegativeButton("بازدید از سایت", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(siteUrl))); } catch (Exception ignored) {}
                        finish();
                    }
                })
                .create();
        dialog.show();

        final Button bazaarButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (bazaarButton == null) return;

        final Runnable unlockRunnable = new Runnable() {
            @Override
            public void run() {
                unlockTriggered[0] = true;
                if (dialog.isShowing()) showDeviceUnlockDialog(dialog);
            }
        };

        // A normal tap still opens Café Bazaar. Only a full 10-second hold reveals
        // the hidden, device-local unlock prompt.
        bazaarButton.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    unlockTriggered[0] = false;
                    handler.postDelayed(unlockRunnable, APP_LOCK_UNLOCK_HOLD_MS);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    handler.removeCallbacks(unlockRunnable);
                }
                return false;
            }
        });
        bazaarButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (unlockTriggered[0]) {
                    unlockTriggered[0] = false;
                    return;
                }
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(bazaarUrl))); } catch (Exception ignored) {}
                dialog.dismiss();
                finish();
            }
        });
    }

    private void showDeviceUnlockDialog(final AlertDialog lockDialog) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("رمز");
        input.setSingleLine(true);
        int pad = (int) dp(20);
        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setPadding(pad, 0, pad, 0);
        wrapper.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        final AlertDialog unlockDialog = new AlertDialog.Builder(this)
                .setTitle("باز کردن قفل روی این دستگاه")
                .setMessage("قفل فقط روی همین دستگاه غیرفعال می‌شود و فایل نصب‌شده همچنان قفل دارد.")
                .setView(wrapper)
                .setCancelable(true)
                .setPositiveButton("تأیید", null)
                .setNegativeButton("انصراف", null)
                .create();
        unlockDialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                unlockDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!APP_LOCK_DEVICE_PASSWORD.equals(input.getText().toString().trim())) {
                            input.setError("رمز اشتباه است");
                            input.setText("");
                            return;
                        }
                        PreferenceManager.getDefaultSharedPreferences(GameLauncherActivity.this)
                                .edit().putBoolean(KEY_APP_LOCK_DEVICE_BYPASS, true).apply();
                        unlockDialog.dismiss();
                        if (lockDialog.isShowing()) lockDialog.dismiss();
                        launchMain();
                    }
                });
                input.requestFocus();
            }
        });
        unlockDialog.show();
    }

    private void bindViews() {
        coverView = findViewById(R.id.ps1_cover);
        gameNameView = findViewById(R.id.ps1_game_name);
        playButton = findViewById(R.id.ps1_btn_play);
        downloadButton = findViewById(R.id.ps1_btn_download);
        settingsButton = findViewById(R.id.ps1_btn_settings);
        burgerButton = findViewById(R.id.ps1_burger);
        drawerScrim = findViewById(R.id.ps1_scrim);
        drawerView = findViewById(R.id.ps1_drawer);
        panelView = findViewById(R.id.ps1_panel);
        stackView = findViewById(R.id.ps1_stack);
        suggestView = findViewById(R.id.ps1_suggest);
        suggestRow = findViewById(R.id.ps1_suggest_row);
        brandFooterView = findViewById(R.id.ps1_brand_footer);
        footerWords = new TextView[]{
                findViewById(R.id.ps1_word1), findViewById(R.id.ps1_word2),
                findViewById(R.id.ps1_word3), findViewById(R.id.ps1_word4),
                findViewById(R.id.ps1_word5)};
        sparksHost = findViewById(R.id.ps1_sparks);
        blob1 = findViewById(R.id.ps1_blob1);
        blob2 = findViewById(R.id.ps1_blob2);
        blob3 = findViewById(R.id.ps1_blob3);

        detailView = findViewById(R.id.ps1_detail);
        detailCover = findViewById(R.id.ps1_detail_cover);
        detailTitle = findViewById(R.id.ps1_detail_title);
        detailMetas = new TextView[]{
                findViewById(R.id.ps1_detail_meta1), findViewById(R.id.ps1_detail_meta2),
                findViewById(R.id.ps1_detail_meta3), findViewById(R.id.ps1_detail_meta4)};
        detailDesc = findViewById(R.id.ps1_detail_desc);
        detailBazaar = findViewById(R.id.ps1_detail_bazaar);
        storeView = findViewById(R.id.ps1_store);
        storeGrid = findViewById(R.id.ps1_store_grid);
        storeEmpty = findViewById(R.id.ps1_store_empty);
        storeRetry = findViewById(R.id.ps1_store_retry);
        requestView = findViewById(R.id.ps1_request);
        contactView = findViewById(R.id.ps1_contact);
        sheetScrim = findViewById(R.id.ps1_sheet_scrim);
        sheetView = findViewById(R.id.ps1_sheet);
        settingsScrim = findViewById(R.id.ps1_set_scrim);
        settingsView = findViewById(R.id.ps1_set_sheet);
        rateScrim = findViewById(R.id.ps1_rate_scrim);
        rateBox = findViewById(R.id.ps1_rate_box);
        exitView = findViewById(R.id.ps1_exit);
        toastView = findViewById(R.id.ps1_toast);

        dlgStatus = findViewById(R.id.ps1_dlg_status);
        dlgPercent = findViewById(R.id.ps1_dlg_percent);
        dlgDetail = findViewById(R.id.ps1_dlg_detail);
        dlgFile = findViewById(R.id.ps1_dlg_file);
        dlgProgress = findViewById(R.id.ps1_dlg_progress);
        dlgPause = findViewById(R.id.ps1_dlg_pause);
        dlgCancel = findViewById(R.id.ps1_dlg_cancel);
        dlgPlay = findViewById(R.id.ps1_dlg_play);
        sheetWords = new TextView[]{
                findViewById(R.id.ps1_sheet_word1), findViewById(R.id.ps1_sheet_word2),
                findViewById(R.id.ps1_sheet_word3), findViewById(R.id.ps1_sheet_word4),
                findViewById(R.id.ps1_sheet_word5)};

        stars = new TextView[]{
                findViewById(R.id.ps1_star1), findViewById(R.id.ps1_star2),
                findViewById(R.id.ps1_star3), findViewById(R.id.ps1_star4),
                findViewById(R.id.ps1_star5)};
        rateHint = findViewById(R.id.ps1_rate_hint);
        rateGo = findViewById(R.id.ps1_rate_go);
        updateButton = findViewById(R.id.ps1_update_button);
        menuVersionView = findViewById(R.id.ps1_menu_version);

        graphicsButtons = new Button[]{
                findViewById(R.id.ps1_gfx1), findViewById(R.id.ps1_gfx2),
                findViewById(R.id.ps1_gfx3)};
    }

    private void setupLauncherButtons() {
        findViewById(R.id.ps1_cover_click).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMainDetail();
            }
        });
        playButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (playEnabled)
                    animateLaunch();
            }
        });
        downloadButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                hideOverlay(detailView);
                showDownloadSheet();
            }
        });
        settingsButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                showOverlay(settingsView);
                settingsScrim.setVisibility(View.VISIBLE);
            }
        });
    }

    /**
     * هر بار باز شدن اپ، نسخهٔ منتشرشدهٔ همان بازی را از سایت می‌خواند.
     * اگر نسخهٔ تازه‌تر باشد، فلش بروزرسانی در صفحهٔ اصلی ظاهر می‌شود و
     * فقط یک بار برای هر نسخه پیغام می‌دهد.
     */
    private void setupUpdateCheck() {
        bindVersionInfo();
        if (updateButton != null) {
            updateButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeMenu();
                    showUpdateDialog();
                }
            });
        }
        applyUpdateState(SiteConfig.latestVersionCode(this), SiteConfig.apkUrl(this));
        SiteConfig.refreshGameConfig(this, getString(R.string.ps1_game_slug), new Runnable() {
            @Override
            public void run() {
                applyUpdateState(
                        SiteConfig.latestVersionCode(GameLauncherActivity.this),
                        SiteConfig.apkUrl(GameLauncherActivity.this));
            }
        });
    }

    private void bindVersionInfo() {
        if (menuVersionView == null)
            return;
        int code = SiteConfig.installedVersionCode(this);
        String name = SiteConfig.installedVersionName(this);
        if (name == null || name.trim().isEmpty())
            name = String.valueOf(code);
        String text = "نسخهٔ فعلی: " + name + "  •  بیلد " + code;
        menuVersionView.setText(text);
        Log.i(TAG, "menu version -> " + text);
    }

    private void applyUpdateState(int remoteCode, String apkUrl) {
        latestVersionCode = remoteCode;
        latestApkUrl = apkUrl == null ? "" : apkUrl.trim();
        int installed = SiteConfig.installedVersionCode(this);
        boolean available = latestVersionCode > installed && !latestApkUrl.isEmpty();
        Log.i(TAG, "update check -> installed=" + installed + " latest=" + latestVersionCode
                + " available=" + available + " apk=" + latestApkUrl);
        if (updateButton != null) {
            updateButton.setVisibility(available ? View.VISIBLE : View.GONE);
            if (available) {
                updateButton.setAlpha(0f);
                updateButton.animate().alpha(1f).setDuration(420).start();
            }
        }
        if (available)
            maybePromptUpdate();
    }

    private void maybePromptUpdate() {
        if (updatePromptShown)
            return;
        int prompted = PreferenceManager.getDefaultSharedPreferences(this)
                .getInt(KEY_UPDATE_PROMPTED_VERSION, 0);
        if (latestVersionCode <= prompted)
            return;
        updatePromptShown = true;
        PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putInt(KEY_UPDATE_PROMPTED_VERSION, latestVersionCode).apply();
        showUpdateDialog();
    }

    private void showUpdateDialog() {
        if (isFinishing())
            return;
        int installed = SiteConfig.installedVersionCode(this);
        if (latestVersionCode <= installed || latestApkUrl.isEmpty()) {
            showToast("نسخهٔ نصب‌شده به‌روز است.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("بروزرسانی جدید آماده است")
                .setMessage("نسخهٔ تازهٔ این بازی منتشر شد.\n\n"
                        + "نسخهٔ فعلی شما: " + SiteConfig.installedVersionName(this) + "\n"
                        + "نسخهٔ جدید: 2." + latestVersionCode + "\n\n"
                        + "همین حالا دانلود و نصب شود؟")
                .setPositiveButton("دانلود و به‌روزرسانی", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startApkUpdate();
                    }
                })
                .setNegativeButton("بعداً", null)
                .show();
    }

    private void startApkUpdate() {
        final String url = latestApkUrl;
        if (url.isEmpty()) {
            showToast("لینک بروزرسانی پیدا نشد.");
            return;
        }
        // از اندروید ۸ به بعد نصب APK نیاز به اجازهٔ جداگانه دارد.
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            showInstallPermissionDialog();
            return;
        }

        final ProgressDialog progress = new ProgressDialog(this);
        progress.setTitle("دریافت بروزرسانی");
        progress.setMessage("در حال دانلود نسخهٔ جدید…");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    File dir = new File(getExternalFilesDir(null), "updates");
                    if (!dir.isDirectory() && !dir.mkdirs())
                        throw new Exception("پوشهٔ بروزرسانی ساخته نشد");
                    final File target = new File(dir, "ps1-update-" + latestVersionCode + ".apk");
                    connection = (HttpURLConnection) new URL(url).openConnection();
                    connection.setConnectTimeout(20000);
                    connection.setReadTimeout(30000);
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("User-Agent", "PS1App-Updater");
                    int code = connection.getResponseCode();
                    if (code != HttpURLConnection.HTTP_OK)
                        throw new Exception("HTTP " + code);

                    long total = -1;
                    try {
                        total = Long.parseLong(String.valueOf(connection.getHeaderField("Content-Length")));
                    } catch (Exception ignored) {
                    }
                    final long totalBytes = total;
                    if (totalBytes > 0) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                progress.setIndeterminate(false);
                                progress.setMax(100);
                            }
                        });
                    }

                    InputStream input = connection.getInputStream();
                    FileOutputStream output = new FileOutputStream(target);
                    byte[] buffer = new byte[64 * 1024];
                    long done = 0;
                    int lastPercent = -1;
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        output.write(buffer, 0, read);
                        done += read;
                        if (totalBytes > 0) {
                            int percent = (int) (done * 100L / totalBytes);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                final int shown = percent;
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        progress.setProgress(shown);
                                    }
                                });
                            }
                        }
                    }
                    output.flush();
                    output.close();
                    input.close();

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            progress.dismiss();
                            installApk(target);
                        }
                    });
                } catch (final Exception error) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            progress.dismiss();
                            showToast("دانلود بروزرسانی ناموفق بود؛ در مرورگر باز می‌شود.");
                            openUrl(url);
                        }
                    });
                } finally {
                    if (connection != null)
                        connection.disconnect();
                }
            }
        }, "ps1-apk-update").start();
    }

    private void installApk(File apk) {
        // مسیر اصلی: نشست PackageInstaller. چون برنامه در حال به‌روزرسانی خودش است و
        // مجوز UPDATE_PACKAGES_WITHOUT_USER_ACTION را دارد، اندروید نصب را بدون
        // پنجرهٔ تأیید و بدون اسکن/هشدار Play Protect انجام می‌دهد.
        if (installApkWithSession(apk))
            return;
        // مسیر پشتیبان: اگر ساخت نشست ممکن نشد، همان روش قبلی باز می‌شود.
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".updates", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "install intent failed -> " + e);
            showToast("نصب خودکار ممکن نشد؛ فایل در پوشهٔ برنامه ذخیره شد.");
        }
    }

    /**
     * نصب APK از طریق PackageInstaller. روی اندروید ۱۲ به بعد با
     * USER_ACTION_NOT_REQUIRED و مجوز UPDATE_PACKAGES_WITHOUT_USER_ACTION،
     * چون بسته در حال به‌روزرسانی خودش است، نصب بی‌صدا انجام می‌شود.
     *
     * @return true اگر نشست با موفقیت ساخته و commit شد.
     */
    private boolean installApkWithSession(File apk) {
        if (Build.VERSION.SDK_INT < 21)
            return false;
        PackageInstaller.Session session = null;
        try {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            // نشست‌های نیمه‌کارهٔ قبلی را پاک می‌کنیم تا فضای ذخیره‌سازی اشغال نشود.
            try {
                for (PackageInstaller.SessionInfo info : installer.getMySessions()) {
                    try {
                        installer.abandonSession(info.getSessionId());
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }

            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(getPackageName());
            params.setSize(apk.length());
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(
                        PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }

            int sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            InputStream input = null;
            OutputStream output = null;
            try {
                input = new FileInputStream(apk);
                output = session.openWrite("ps1-update.apk", 0, apk.length());
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1)
                    output.write(buffer, 0, read);
                session.fsync(output);
            } finally {
                if (output != null) {
                    try {
                        output.close();
                    } catch (Exception ignored) {
                    }
                }
                if (input != null) {
                    try {
                        input.close();
                    } catch (Exception ignored) {
                    }
                }
            }

            Intent statusIntent = new Intent(this, ApkInstallReceiver.class)
                    .setAction(ApkInstallReceiver.ACTION_INSTALL_STATUS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31)
                flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent pendingIntent =
                    PendingIntent.getBroadcast(this, sessionId, statusIntent, flags);
            session.commit(pendingIntent.getIntentSender());
            Log.i(TAG, "install session committed -> id=" + sessionId
                    + " size=" + apk.length());
            return true;
        } catch (Exception e) {
            Log.w(TAG, "install session failed -> " + e);
            return false;
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void showInstallPermissionDialog() {
        new AlertDialog.Builder(this)
                .setTitle("اجازهٔ نصب برنامه")
                .setMessage("برای نصب بروزرسانی، به این برنامه اجازهٔ نصب بدهید و سپس دوباره روی فلش بروزرسانی بزنید.")
                .setPositiveButton("تنظیمات", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            try {
                                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES));
                            } catch (Exception ignored) {
                            }
                        }
                    }
                })
                .setNegativeButton("بعداً", null)
                .show();
    }

    private void setupMenu() {
        burgerButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (menuOpen)
                    closeMenu();
                else
                    openMenu();
            }
        });
        drawerScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
            }
        });
        findViewById(R.id.ps1_menu_store).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                showOverlay(storeView);
                // با هر بار باز کردن فروشگاه، فهرست تازه از سایت گرفته می‌شود
                // تا بازی‌های تازه‌منتشرشده بدون به‌روزرسانی اپ ظاهر شوند.
                loadStoreGames();
            }
        });
        findViewById(R.id.ps1_menu_request).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                showOverlay(requestView);
                updateContactLinks();
                SiteConfig.refresh(GameLauncherActivity.this, new Runnable() {
                    @Override
                    public void run() {
                        updateContactLinks();
                    }
                });
            }
        });
        findViewById(R.id.ps1_menu_contact).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                showOverlay(contactView);
                updateContactLinks();
                // آیدی‌ها همیشه از پنل خوانده می‌شوند؛ تغییر آن‌ها نیازی به آپدیت اپ ندارد.
                SiteConfig.refresh(GameLauncherActivity.this, new Runnable() {
                    @Override
                    public void run() {
                        updateContactLinks();
                    }
                });
            }
        });
        findViewById(R.id.ps1_menu_site).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                String site = SiteConfig.siteUrl(GameLauncherActivity.this);
                if (site == null || site.trim().isEmpty()) {
                    showToast(getString(R.string.ps1_site) + " بزودی معرفی میشود.");
                } else {
                    openUrl(site);
                }
            }
        });
        findViewById(R.id.ps1_menu_exit).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openRating();
            }
        });
    }

    private void openMenu() {
        menuOpen = true;
        drawerScrim.setVisibility(View.VISIBLE);
        drawerScrim.animate().alpha(1f).setDuration(280);
        drawerView.animate().translationX(0f).setDuration(340).setInterpolator(
                new android.view.animation.DecelerateInterpolator());
        burgerButton.setImageResource(R.drawable.ic_exit);
    }

    private void closeMenu() {
        if (!menuOpen)
            return;
        menuOpen = false;
        drawerScrim.animate().alpha(0f).setDuration(280).withEndAction(new Runnable() {
            @Override
            public void run() {
                drawerScrim.setVisibility(View.GONE);
            }
        });
        drawerView.animate().translationX(-dp(320)).setDuration(340);
        burgerButton.setImageResource(R.drawable.ic_menu);
    }

    private void setupOverlays() {
        findViewById(R.id.ps1_detail_close).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideOverlay(detailView);
                hideOverlay(storeView);
            }
        });
        detailBazaar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String url = detailBazaarUrl;
                if (url == null || url.trim().isEmpty())
                    url = SiteConfig.gameBazaarUrl(GameLauncherActivity.this);
                openUrl(url);
            }
        });
        storeRetry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadStoreGames();
            }
        });
        findViewById(R.id.ps1_store_close).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideOverlay(storeView);
            }
        });
        findViewById(R.id.ps1_req_close).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideOverlay(requestView);
            }
        });
        findViewById(R.id.ps1_contact_close).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideOverlay(contactView);
            }
        });

        setupRequestForm();
        setupContactForm();
        setupDownloadSheet();
        setupGraphicsSheet();
    }

    private void setupRequestForm() {
        findViewById(R.id.ps1_req_tg).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMessenger(SiteConfig.telegramUrl(GameLauncherActivity.this));
            }
        });
        findViewById(R.id.ps1_req_bale).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMessenger(SiteConfig.baleUrl(GameLauncherActivity.this));
            }
        });
        updateContactLinks();
    }

    private void setupContactForm() {
        findViewById(R.id.ps1_contact_tg).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMessenger(SiteConfig.telegramUrl(GameLauncherActivity.this));
            }
        });
        findViewById(R.id.ps1_contact_bale).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMessenger(SiteConfig.baleUrl(GameLauncherActivity.this));
            }
        });
        updateContactLinks();
    }

    private void updateContactLinks() {
        updateContactLabel(R.id.ps1_contact_tg_id, SiteConfig.telegramId(this));
        updateContactLabel(R.id.ps1_contact_bale_id, SiteConfig.baleId(this));
        updateContactLabel(R.id.ps1_req_tg_id, SiteConfig.telegramId(this));
        updateContactLabel(R.id.ps1_req_bale_id, SiteConfig.baleId(this));
    }

    private void updateContactLabel(int viewId, String id) {
        TextView label = findViewById(viewId);
        if (label == null)
            return;
        label.setText(id == null || id.trim().isEmpty()
                ? getString(R.string.ps1_contact_not_set) : id.trim());
    }

    private void openMessenger(String url) {
        if (url == null || url.trim().isEmpty()) {
            showToast(getString(R.string.ps1_contact_not_set));
            return;
        }
        openUrl(url.trim());
    }

    private void setupDownloadSheet() {
        dlgPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DownloadTask current = activeDownloader;
                if (current == null || !current.isRunning())
                    return;
                current.togglePause();
                DownloadNotificationService.paused(getApplicationContext(), current.isPaused());
                updatePauseLabel();
            }
        });
        dlgCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelDownloads();
                hideDownloadSheet();
            }
        });
        findViewById(R.id.ps1_sheet_close).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideDownloadSheet();
            }
        });
        sheetScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideDownloadSheet();
            }
        });
        dlgPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideDownloadSheet();
                animateLaunch();
            }
        });
    }

    private void setupGraphicsSheet() {
        findViewById(R.id.ps1_set_close).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideSettingsSheet();
            }
        });
        settingsScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideSettingsSheet();
            }
        });
        for (int i = 0; i < graphicsButtons.length; i++) {
            final int index = i;
            graphicsButtons[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    PreferenceManager.getDefaultSharedPreferences(GameLauncherActivity.this)
                            .edit().putInt("ps1_graphics", index).commit();
                    applyGraphicsPreset(index);
                    applyGraphicsSelection(index);
                }
            });
        }
    }

    private void setupRating() {
        rateScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideRating();
            }
        });
        for (int i = 0; i < stars.length; i++) {
            final int index = i;
            stars[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int j = 0; j < stars.length; j++) {
                        stars[j].setTextColor(j <= index
                                ? getResources().getColor(android.R.color.holo_orange_light)
                                : getResources().getColor(android.R.color.darker_gray));
                    }
                    String count = String.valueOf(index + 1);
                    rateHint.setText(getString(R.string.ps1_rate_selected, toFa(count)));
                    rateGo.setEnabled(true);
                }
            });
        }
        rateGo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(SiteConfig.gameBazaarUrl(GameLauncherActivity.this));
            }
        });
        findViewById(R.id.ps1_rate_later).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showExit();
            }
        });
    }

    private void showExit() {
        hideRating();
        showOverlay(exitView);
        cancelExitClose();
        exitCloseRunnable = new Runnable() {
            @Override
            public void run() {
                finish();
            }
        };
        handler.postDelayed(exitCloseRunnable, 3000L);
    }

    private void cancelExitClose() {
        if (exitCloseRunnable == null)
            return;
        handler.removeCallbacks(exitCloseRunnable);
        exitCloseRunnable = null;
    }

    private void loadStoreGames() {
        if (storeLoading || !uiAlive())
            return;
        storeLoading = true;
        if (storeGames.isEmpty()) {
            suggestView.setVisibility(View.GONE);
            storeGrid.removeAllViews();
        }
        updateStoreState();

        GamesCatalog.load(this, new GamesCatalog.Callback() {
            @Override
            public void onLoaded(List<StoreGame> games) {
                if (!uiAlive())
                    return;
                storeLoading = false;
                storeLoadFailed = false;
                storeGames.clear();
                if (games != null)
                    storeGames.addAll(games);
                renderSuggestions();
                renderStore();
            }

            @Override
            public void onError(String message) {
                if (!uiAlive())
                    return;
                storeLoading = false;
                storeLoadFailed = true;
                renderSuggestions();
                renderStore();
            }
        });
    }

    private void renderSuggestions() {
        suggestRow.removeAllViews();
        String currentSlug = getString(R.string.ps1_game_slug);
        List<StoreGame> candidates = new ArrayList<>();
        for (StoreGame game : storeGames) {
            if (!currentSlug.equals(game.slug))
                candidates.add(game);
        }
        Collections.shuffle(candidates);
        int count = Math.min(3, candidates.size());
        if (count == 0) {
            suggestView.setVisibility(View.GONE);
            return;
        }
        suggestView.setVisibility(View.VISIBLE);
        for (int i = 0; i < count; i++) {
            View card = makeGameCard(candidates.get(i), (int) dp(76));
            LinearLayout.LayoutParams cardLp = (LinearLayout.LayoutParams) card.getLayoutParams();
            cardLp.rightMargin = (int) dp(4);
            suggestRow.addView(card, cardLp);
        }
    }

    private void renderStore() {
        storeGrid.removeAllViews();
        for (int i = 0; i < storeGames.size(); i++) {
            View card = makeGameCard(storeGames.get(i), (int) dp(158));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / 2),
                    GridLayout.spec(i % 2));
            lp.width = (int) dp(158 + 16);
            lp.height = GridLayout.LayoutParams.WRAP_CONTENT;
            lp.setMargins(0, 0, (int) dp(11), (int) dp(11));
            card.setLayoutParams(lp);
            storeGrid.addView(card);
        }
        updateStoreState();
    }

    private void updateStoreState() {
        if (storeEmpty == null || storeRetry == null)
            return;
        if (storeLoading && storeGames.isEmpty()) {
            storeEmpty.setText(R.string.ps1_store_loading);
            storeEmpty.setVisibility(View.VISIBLE);
            storeRetry.setVisibility(View.GONE);
        } else if (storeGames.isEmpty()) {
            storeEmpty.setText(storeLoadFailed
                    ? R.string.ps1_store_error : R.string.ps1_store_empty);
            storeEmpty.setVisibility(View.VISIBLE);
            storeRetry.setVisibility(storeLoadFailed ? View.VISIBLE : View.GONE);
        } else {
            storeEmpty.setVisibility(View.GONE);
            storeRetry.setVisibility(View.GONE);
        }
    }

    private View makeGameCard(final StoreGame game, int width) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.ps1_row_card);
        card.setPadding((int) dp(8), (int) dp(8), (int) dp(8), (int) dp(8));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                width + (int) dp(16), LinearLayout.LayoutParams.WRAP_CONTENT));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openStoreDetail(game);
            }
        });

        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageResource(R.drawable.ps1_cover);
        CoverLoader.load(image, game.coverUrl);
        LinearLayout.LayoutParams imageLp = new LinearLayout.LayoutParams(
                width, LinearLayout.LayoutParams.WRAP_CONTENT);
        image.setLayoutParams(imageLp);

        TextView label = new TextView(this);
        label.setText(game.name);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(0xFFe8edf7);
        label.setTextSize(11);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = (int) dp(7);
        label.setLayoutParams(labelLp);

        card.addView(image);
        card.addView(label);
        return card;
    }

    private void openMainDetail() {
        detailBazaarUrl = null;
        detailTitle.setText(BuildConfig.GAME_NAME);
        detailMetas[0].setText(R.string.ps1_detail_platform);
        detailMetas[1].setText(R.string.ps1_detail_disc);
        detailMetas[1].setTextColor(0xFFe8edf7);
        detailMetas[1].setVisibility(View.VISIBLE);
        detailMetas[2].setText(R.string.ps1_detail_year);
        detailMetas[2].setVisibility(View.VISIBLE);
        detailMetas[3].setText(R.string.ps1_detail_translated);
        detailMetas[3].setTextColor(0xFF22d3ee);
        detailMetas[3].setVisibility(View.VISIBLE);
        detailDesc.setText(BuildConfig.GAME_DESCRIPTION);
        detailBazaar.setVisibility(View.GONE);
        detailCover.setTag(null);
        detailCover.setColorFilter(null);
        detailCover.setImageResource(R.drawable.ps1_cover);
        showOverlay(detailView);
    }

    private void openStoreDetail(StoreGame game) {
        String catalogBazaarUrl = game.bazaarUrl == null ? "" : game.bazaarUrl.trim();
        detailBazaarUrl = (!catalogBazaarUrl.isEmpty() && !SiteConfig.isBazaarHome(catalogBazaarUrl))
                ? catalogBazaarUrl : SiteConfig.gameBazaarUrl(this);
        detailTitle.setText(game.name);

        String platform = game.platformLine();
        detailMetas[0].setText(platform.isEmpty()
                ? getString(R.string.ps1_detail_platform) : platform);
        String genreYear = game.genreYearLine();
        detailMetas[1].setText(genreYear);
        detailMetas[1].setTextColor(0xFFe8edf7);
        detailMetas[1].setVisibility(genreYear.isEmpty() ? View.GONE : View.VISIBLE);
        detailMetas[2].setVisibility(View.GONE);
        detailMetas[3].setVisibility(View.GONE);
        detailDesc.setText(game.description.isEmpty()
                ? getString(R.string.ps1_detail_no_desc) : game.description);

        detailCover.setImageResource(R.drawable.ps1_cover);
        detailCover.setColorFilter(null);
        if (game.coverUrl.isEmpty()) {
            detailCover.setTag(null);
        } else {
            CoverLoader.load(detailCover, game.coverUrl);
        }
        detailBazaar.setVisibility(View.VISIBLE);
        showOverlay(detailView);
    }

    private void showOverlay(View view) {
        hideAllOverlays(view);
        view.setAlpha(0f);
        view.setTranslationY(dp(36));
        view.setVisibility(View.VISIBLE);
        view.animate().alpha(1f).translationY(0f).setDuration(360)
                .setInterpolator(new android.view.animation.DecelerateInterpolator());
    }

    private void hideOverlay(View view) {
        if (view == exitView)
            cancelExitClose();
        if (view.getVisibility() != View.VISIBLE)
            return;
        view.animate().alpha(0f).translationY(dp(24)).setDuration(240)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        view.setVisibility(View.GONE);
                        view.setAlpha(1f);
                        view.setTranslationY(0f);
                    }
                });
    }

    private void hideAllOverlays(View keep) {
        View[] all = new View[]{detailView, storeView, requestView, contactView,
                sheetView, settingsView, rateBox, exitView};
        for (View view : all) {
            if (view != keep)
                hideOverlay(view);
        }
        if (keep != sheetView)
            sheetScrim.setVisibility(View.GONE);
        if (keep != settingsView)
            settingsScrim.setVisibility(View.GONE);
        if (keep != rateBox)
            rateScrim.setVisibility(View.GONE);
    }

    private void showDownloadSheet() {
        showOverlay(sheetView);
        sheetScrim.setVisibility(View.VISIBLE);
        syncDownloadState();
        if (!busy && downloadEnabled)
            startDownloads();
    }

    private void hideDownloadSheet() {
        hideOverlay(sheetView);
        sheetScrim.setVisibility(View.GONE);
    }

    private void hideSettingsSheet() {
        hideOverlay(settingsView);
        settingsScrim.setVisibility(View.GONE);
    }

    private void openRating() {
        closeMenu();
        hideAllOverlays(rateBox);
        rateScrim.setVisibility(View.VISIBLE);
        showOverlay(rateBox);
    }

    private void hideRating() {
        hideOverlay(rateBox);
        rateScrim.setVisibility(View.GONE);
    }

    private int loadGraphicsSelection() {
        int saved = PreferenceManager.getDefaultSharedPreferences(this)
                .getInt("ps1_graphics", 0);
        // گزینهٔ «خیلی بالا» حذف شده است؛ مقدار قدیمی ذخیره‌شده به «بالا» محدود می‌شود.
        return Math.max(0, Math.min(saved, GFX_RESOLUTION_SCALE.length - 1));
    }

    private void applyGraphicsPreset(int index) {
        if (index < 0 || index >= GFX_RESOLUTION_SCALE.length)
            index = 0;

        SharedPreferences.Editor editor =
                PreferenceManager.getDefaultSharedPreferences(this).edit();
        editor.putString("GPU/Renderer", "OpenGL");
        editor.putString("GPU/ResolutionScale", String.valueOf(GFX_RESOLUTION_SCALE[index]));
        // Androidhost overrides Multisamples from the MSAA key while loading settings.
        editor.putString("GPU/Multisamples", GFX_MSAA[index]);
        editor.putString("GPU/MSAA", GFX_MSAA[index]);
        editor.putString("GPU/TextureFilter", GFX_TEXTURE_FILTER[index]);
        editor.putString("GPU/DownsampleMode", GFX_DOWNSAMPLE_MODE[index]);
        editor.putBoolean("GPU/TrueColor", GFX_TRUE_COLOR[index]);
        editor.putBoolean("GPU/ScaledDithering", GFX_SCALED_DITHERING[index]);
        editor.putBoolean("GPU/DisableInterlacing", true);
        editor.putBoolean("GPU/ForceNTSCTimings", false);
        editor.putBoolean("GPU/WidescreenHack", GFX_WIDESCREEN_HACK[index]);
        editor.putBoolean("GPU/ChromaSmoothing24Bit", GFX_CHROMA_SMOOTHING[index]);
        editor.putBoolean("GPU/PGXPEnable", GFX_PGXP[index]);
        editor.putBoolean("GPU/PGXPCulling", true);
        editor.putBoolean("GPU/PGXPTextureCorrection", true);
        editor.putBoolean("GPU/PGXPPreserveProjFP", false);
        editor.putBoolean("GPU/PGXPDepthBuffer", false);
        editor.putBoolean("GPU/PGXPVertexCache", false);
        editor.putBoolean("GPU/PGXPCPU", false);
        editor.putBoolean("Main/DisableAllEnhancements", false);
        editor.putBoolean("Display/LinearFiltering", GFX_LINEAR_FILTERING[index]);
        editor.commit();

        if (AndroidHostInterface.hasInstance())
            AndroidHostInterface.getInstance().applySettings();
    }

    private void applyGraphicsSelection(int index) {
        for (int i = 0; i < graphicsButtons.length; i++)
            graphicsButtons[i].setBackgroundResource(i == index
                    ? R.drawable.ps1_btn_download : R.drawable.ps1_btn_settings);
    }

    private void showToast(String message) {
        toastView.setText(message);
        toastView.setVisibility(View.VISIBLE);
        toastView.setAlpha(1f);
        if (toastRunnable != null)
            handler.removeCallbacks(toastRunnable);
        toastRunnable = new Runnable() {
            @Override
            public void run() {
                toastView.animate().alpha(0f).setDuration(280).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        toastView.setVisibility(View.GONE);
                        toastView.setAlpha(1f);
                    }
                });
            }
        };
        handler.postDelayed(toastRunnable, 2600);
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {
            showToast("امکان باز کردن پیوند وجود ندارد.");
        }
    }

    @Override
    public void onBackPressed() {
        if (exitView.getVisibility() == View.VISIBLE) {
            cancelExitClose();
            finish();
        } else if (rateBox.getVisibility() == View.VISIBLE) {
            hideRating();
        } else if (settingsView.getVisibility() == View.VISIBLE) {
            hideSettingsSheet();
        } else if (sheetView.getVisibility() == View.VISIBLE) {
            hideDownloadSheet();
        } else if (requestView.getVisibility() == View.VISIBLE) {
            hideOverlay(requestView);
        } else if (contactView.getVisibility() == View.VISIBLE) {
            hideOverlay(contactView);
        } else if (storeView.getVisibility() == View.VISIBLE) {
            hideOverlay(storeView);
        } else if (detailView.getVisibility() == View.VISIBLE) {
            hideOverlay(detailView);
        } else if (menuOpen) {
            closeMenu();
        } else {
            openRating();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            pendingDownloadStart = false;
            startDownloads();
            return;
        }
        if (requestCode != REQUEST_STORAGE)
            return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            prepare();
        } else {
            setStatus(getString(R.string.ps1_error_prefix) +
                    getString(R.string.main_activity_external_storage_permissions_error));
            syncDownloadState();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
    }

    private boolean hasStoragePermissions() {
        // Android 13+ ignores the legacy storage permissions for apps that
        // target a recent SDK. All game data lives in app-specific storage
        // (getObbDir / getExternalFilesDir), so no runtime permission is needed.
        if (Build.VERSION.SDK_INT >= 33)
            return true;
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasNotificationPermission() {
        return Build.VERSION.SDK_INT < 33
                || ContextCompat.checkSelfPermission(this, POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void prepare() {
        if (!AndroidHostInterface.hasInstance()) {
            if (!AndroidHostInterface.createInstance(this)) {
                setStatus(getString(R.string.ps1_error_prefix) + "خطا در راهاندازی شبیهساز");
                syncDownloadState();
                return;
            }
            AndroidHostInterface.getInstance().setContext(this);
        }
        refreshState();
    }

    private File obbFile() {
        File dir = getObbDir();
        if (dir == null)
            return null;
        // اول فایل دیتای موجود (حتی با شمارهٔ نسخهٔ قبلی) پیدا می‌شود تا
        // بروزرسانی APK باعث دانلود دوبارهٔ دیتای حجیم نشود.
        File existing = ObbData.findObb(this);
        if (existing != null) {
            Log.i(TAG, "obb found -> " + existing.getName() + " (" + existing.length() + " bytes)");
            return existing;
        }
        Log.i(TAG, "obb missing in " + dir.getAbsolutePath());
        String url = SiteConfig.dataUrl(this, getString(R.string.ps1_data_url));
        int versionCode = 1;
        try {
            versionCode = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception ignored) {
        }
        String name = ObbData.expectedName(getPackageName(), versionCode);
        if (url != null && !url.trim().isEmpty()) {
            String candidate = url.substring(url.lastIndexOf('/') + 1);
            if (candidate.endsWith(".obb") && candidate.startsWith("main."))
                name = candidate;
        }
        return new File(dir, name);
    }

    private File biosZipFile() {
        return new File(getFilesDir(), "bios-pack.zip");
    }

    private File gameDirectory() {
        return new File(getExternalFilesDir(null), "game");
    }

    private File cueFile() {
        File dir = gameDirectory();
        if (!dir.isDirectory())
            return null;
        File[] files = dir.listFiles();
        if (files == null)
            return null;
        for (File file : files) {
            if (file.isFile() && file.getName().toLowerCase().endsWith(".cue"))
                return file;
        }
        return null;
    }

    private void refreshState() {
        if (busy || launching)
            return;
        DownloadTask running = DownloadNotificationService.activeDownloader;
        if (running != null && running.isRunning()) {
            restoreActiveDownload(running);
            return;
        }
        File obb = obbFile();
        boolean obbReady = false;
        if (obb != null && obb.isFile() && obb.length() > 0L) {
            try {
                ObbData.readMeta(obb);
                obbReady = true;
            } catch (Exception ignored) {
                // فایل ناقص است و باید از نقطهٔ قطع ادامه پیدا کند.
            }
        }
        boolean biosReady = AndroidHostInterface.hasInstance()
                && AndroidHostInterface.getInstance().hasAnyBIOSImages();
        boolean gameReady = cueFile() != null;

        if (obbReady && biosReady && gameReady) {
            setStatus(getString(R.string.ps1_status_ready));
            setProgress(100, -1, -1);
            downloadEnabled = false;
            playEnabled = true;
        } else {
            setStatus(getString(R.string.ps1_status_need_data));
            setProgress(0, -1, -1);
            downloadEnabled = true;
            playEnabled = false;
        }
        pauseEnabled = false;
        cancelEnabled = false;
        syncDownloadState();
    }

    private void syncDownloadState() {
        if (!uiAlive())
            return;
        dlgStatus.setText(currentStatus);
        dlgDetail.setText(currentDetail);
        dlgPercent.setText(toFa(String.valueOf(Math.max(0, currentPercent))) + "٪");
        dlgProgress.setIndeterminate(currentIndeterminate);
        if (!currentIndeterminate)
            dlgProgress.setProgress(currentPercent);

        // Keep the button available while a download is active: closing the bottom
        // sheet must not hide the only way back to its progress.
        downloadButton.setVisibility((downloadEnabled || busy) ? View.VISIBLE : View.GONE);
        playButton.setEnabled(playEnabled);
        dlgPause.setEnabled(pauseEnabled);
        dlgCancel.setEnabled(cancelEnabled);
        dlgPlay.setVisibility(playEnabled ? View.VISIBLE : View.GONE);

        LinearLayout.LayoutParams playLp;
        if (downloadEnabled) {
            playLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            playLp.setMargins(0, 0, (int) dp(10), 0);
        } else {
            playLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            playLp.setMargins(0, 0, 0, 0);
        }
        playButton.setLayoutParams(playLp);

        LinearLayout.LayoutParams downloadLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        downloadButton.setLayoutParams(downloadLp);

        updatePauseLabel();
    }

    private void setStatus(String message) {
        currentStatus = message;
        if (!uiAlive() || dlgStatus == null)
            return;
        dlgStatus.setText(message);
    }

    private void setProgress(int percent, long downloaded, long total) {
        setProgress(percent, downloaded, total, -1);
    }

    private void setProgress(int percent, long downloaded, long total, double speed) {
        currentIndeterminate = percent < 0;
        if (!currentIndeterminate)
            currentPercent = Math.max(0, Math.min(100, percent));
        if (!uiAlive())
            return;

        dlgProgress.setIndeterminate(currentIndeterminate);
        if (!currentIndeterminate)
            dlgProgress.setProgress(currentPercent);

        String text;
        if (downloaded >= 0 && total > 0) {
            long speedBytes = speed < 0 ? 0L : (long) speed;
            text = getString(R.string.ps1_detail_format,
                    formatSize(downloaded), formatSize(total), formatSize(speedBytes));
        } else {
            text = getString(R.string.ps1_detail_unknown);
        }
        currentDetail = text;
        dlgDetail.setText(text);
        dlgPercent.setText(toFa(String.valueOf(Math.max(0, currentPercent))) + "٪");
    }

    private void setPhase(int labelRes, String file) {
        currentPhase = getString(labelRes);
        currentFile = file;
        if (!uiAlive())
            return;
        if (currentPhase.equals(getString(R.string.ps1_dlg_phase_bios))) {
            dlgFile.setText(getString(R.string.ps1_status_downloading_bios));
        } else if (currentPhase.equals(getString(R.string.ps1_dlg_phase_import))) {
            dlgFile.setText(getString(R.string.ps1_status_importing_bios));
        } else if (currentPhase.equals(getString(R.string.ps1_dlg_phase_done))) {
            dlgFile.setText(getString(R.string.ps1_dlg_phase_done));
        } else {
            dlgFile.setText(R.string.ps1_dlg_waiting);
        }
    }

    private void updatePauseLabel() {
        if (!uiAlive() || dlgPause == null)
            return;
        int label = activeDownloader != null && activeDownloader.isPaused()
                ? R.string.ps1_resume : R.string.ps1_pause;
        dlgPause.setText(label);
    }

    private String biosUrl() {
        String url = SiteConfig.biosUrl(this, getString(R.string.ps1_bios_url));
        return url == null || url.trim().isEmpty() ? BIOS_URL : url;
    }

    /** Reattaches a download that kept running while the launcher was closed. */
    private void restoreActiveDownload(DownloadTask downloader) {
        busy = true;
        downloadEnabled = false;
        playEnabled = false;
        pauseEnabled = true;
        cancelEnabled = true;
        activeDownloader = downloader;

        if ("ps1_obb".equals(downloader.key())) {
            obbDownloader = downloader;
            File obb = obbFile();
            if (downloader instanceof ChunkedDownloader) {
                ((ChunkedDownloader) downloader).setCallback(chunkedCallback(biosUrl()));
            } else if (downloader instanceof DataDownloader) {
                ((DataDownloader) downloader).setCallback(obbCallback(biosUrl()));
            }
            setPhase(R.string.ps1_dlg_phase_obb, obb == null ? "" : obb.getName());
            setStatus(getString(R.string.ps1_status_downloading_obb));
        } else {
            biosDownloader = downloader;
            if (downloader instanceof DataDownloader)
                ((DataDownloader) downloader).setCallback(biosCallback());
            setPhase(R.string.ps1_dlg_phase_bios, biosZipFile().getName());
            setStatus(getString(R.string.ps1_status_downloading_bios));
        }
        setProgress(DownloadNotificationService.lastPercent,
                DownloadNotificationService.lastDownloaded,
                DownloadNotificationService.lastTotal,
                DownloadNotificationService.lastSpeed);
        syncDownloadState();
    }

    private DataDownloader.Callback obbCallback(final String finalBiosUrl) {
        return new DataDownloader.Callback() {
            @Override
            public void onProgress(int percent, long downloaded, long total, double speed) {
                DownloadNotificationService.update(getApplicationContext(), percent, downloaded, total, speed);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (busy)
                            setProgress(percent, downloaded, total, speed);
                    }
                });
            }

            @Override
            public void onStatus(String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setStatus(message);
                    }
                });
            }

            @Override
            public void onSuccess() {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        startBiosDownload(finalBiosUrl);
                    }
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        onFailure(message);
                    }
                });
            }
        };
    }

    private DataDownloader.Callback biosCallback() {
        return new DataDownloader.Callback() {
            @Override
            public void onProgress(int percent, long downloaded, long total, double speed) {
                DownloadNotificationService.update(getApplicationContext(), percent, downloaded, total, speed);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (busy)
                            setProgress(percent, downloaded, total, speed);
                    }
                });
            }

            @Override
            public void onStatus(String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setStatus(message);
                    }
                });
            }

            @Override
            public void onSuccess() {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        finishSetup(biosZipFile());
                    }
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        onFailure(message);
                    }
                });
            }
        };
    }

    private ChunkedDownloader.Callback chunkedCallback(final String finalBiosUrl) {
        return new ChunkedDownloader.Callback() {
            @Override
            public void onFile(int index, int total, String name) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (busy)
                            setStatus("دریافت فایل " + toFa(String.valueOf(index))
                                    + " از " + toFa(String.valueOf(total)) + "…");
                    }
                });
            }

            @Override
            public void onProgress(int percent, long downloaded, long total, double speed) {
                DownloadNotificationService.update(getApplicationContext(),
                        percent, downloaded, total, speed);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (busy)
                            setProgress(percent, downloaded, total, speed);
                    }
                });
            }

            @Override
            public void onStatus(String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setStatus(message);
                    }
                });
            }

            @Override
            public void onSuccess(File obbFile) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        startBiosDownload(finalBiosUrl);
                    }
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        onFailure(message);
                    }
                });
            }
        };
    }

    private void startDownloads() {
        DownloadTask running = DownloadNotificationService.activeDownloader;
        if (running != null && running.isRunning()) {
            restoreActiveDownload(running);
            return;
        }
        if (busy || !hasStoragePermissions())
            return;
        if (!hasNotificationPermission() && !notificationPermissionRequested) {
            // The progress bar lives in the notification shade; ask once when
            // the user actually starts a download.
            notificationPermissionRequested = true;
            pendingDownloadStart = true;
            ActivityCompat.requestPermissions(this,
                    new String[]{POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        prepare();
        busy = true;
        downloadEnabled = false;
        playEnabled = false;
        pauseEnabled = true;
        cancelEnabled = true;
        updatePauseLabel();

        final File obb = obbFile();
        if (obb == null) {
            onFailure("پوشهٔ دیتا در دسترس نیست");
            return;
        }

        String dataUrl = SiteConfig.dataUrl(this, getString(R.string.ps1_data_url));
        try { android.util.Log.i("PS1Chunked", "dataUrl=" + dataUrl + " chunked=" + SiteConfig.isChunkedManifest(this, dataUrl) + " rawRes=" + getString(R.string.ps1_data_url)); } catch (Throwable t) { android.util.Log.e("PS1Chunked", "dataUrl log failed", t); }
        final String finalBiosUrl = biosUrl();

        // A complete OBB must never be fetched again just because the BIOS or
        // extraction step failed on a previous launch.
        boolean obbReady = false;
        try {
            ObbData.readMeta(obb);
            obbReady = true;
        } catch (Exception ignored) {
            // Corrupt or unfinished file: the downloader will restart it.
        }
        if (obbReady) {
            startBiosDownload(finalBiosUrl);
            return;
        }

        // حالت تکه‌ای ۱۰۰ مگی: manifest -> فایل 1 تا X -> اسمبل OBB -> تأیید -> اجرا
        if (SiteConfig.isChunkedManifest(this, dataUrl)) {
            setPhase(R.string.ps1_dlg_phase_obb, obb.getName());
            setStatus(getString(R.string.ps1_status_downloading_obb));
            setProgress(-1, -1, -1);
            ChunkedDownloader downloader = new ChunkedDownloader(getApplicationContext(),
                    dataUrl, obb, chunkedCallback(finalBiosUrl));
            obbDownloader = downloader;
            activeDownloader = downloader;
            DownloadNotificationService.started(getApplicationContext(), downloader);
            downloader.start();
            syncDownloadState();
            return;
        }

        setPhase(R.string.ps1_dlg_phase_obb, obb.getName());
        setStatus(getString(R.string.ps1_status_downloading_obb));
        setProgress(-1, -1, -1);
        obbDownloader = new DataDownloader(getApplicationContext(), dataUrl, obb,
                "ps1_obb", obbCallback(finalBiosUrl));
        activeDownloader = obbDownloader;
        DownloadNotificationService.started(getApplicationContext(), obbDownloader);
        obbDownloader.start();
        syncDownloadState();
    }

    private void startBiosDownload(String url) {
        if (!busy)
            return;
        final File zip = biosZipFile();
        setPhase(R.string.ps1_dlg_phase_bios, zip.getName());
        setStatus(getString(R.string.ps1_status_downloading_bios));
        setProgress(-1, -1, -1);
        biosDownloader = new DataDownloader(getApplicationContext(), url, zip,
                "ps1_bios", biosCallback());
        activeDownloader = biosDownloader;
        DownloadNotificationService.started(getApplicationContext(), biosDownloader);
        biosDownloader.start();
        syncDownloadState();
    }

    private void finishSetup(File biosZip) {
        if (!busy)
            return;
        try {
            setPhase(R.string.ps1_dlg_phase_import, biosZip.getName());
            setStatus(getString(R.string.ps1_status_importing_bios));
            BiosInstaller.install(biosZip);

            File obb = obbFile();
            if (obb == null || !obb.isFile())
                throw new Exception("دیتای بازی پیدا نشد");
            setPhase(R.string.ps1_dlg_phase_extract, obb.getName());
            setStatus(getString(R.string.ps1_status_extracting));
            ObbData.extract(obb, gameDirectory());
        } catch (Exception e) {
            onFailure(String.valueOf(e.getMessage()));
            return;
        }

        DownloadNotificationService.finished(getApplicationContext());
        busy = false;
        activeDownloader = null;
        setPhase(R.string.ps1_dlg_phase_done, "");
        setStatus(getString(R.string.ps1_download_done));
        setProgress(100, -1, -1);
        refreshState();
        syncDownloadState();
    }

    private void cancelDownloads() {
        // Only the active phase owns an unfinished file. Cancelling during the
        // BIOS step must not delete the already-completed 700 MB OBB.
        DownloadTask current = activeDownloader;
        if (current != null) {
            current.cancel();
        } else {
            if (obbDownloader != null)
                obbDownloader.stop();
            if (biosDownloader != null)
                biosDownloader.stop();
        }
        DownloadNotificationService.finished(getApplicationContext());
        busy = false;
        activeDownloader = null;
        setStatus(getString(R.string.ps1_download_cancelled));
        refreshState();
        syncDownloadState();
    }

    private void onFailure(String message) {
        DownloadNotificationService.finished(getApplicationContext());
        busy = false;
        activeDownloader = null;
        downloadEnabled = true;
        playEnabled = false;
        pauseEnabled = false;
        cancelEnabled = false;
        setStatus(getString(R.string.ps1_error_prefix) + message);
        syncDownloadState();
    }

    private void animateLaunch() {
        if (launching || busy)
            return;
        launching = true;
        closeMenu();
        hideAllOverlays(null);

        suggestView.animate().alpha(0f).translationY(dp(18)).setDuration(350);
        brandFooterView.animate().alpha(0f).setDuration(350);

        spinPanel();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                zoomPanel();
            }
        }, 1000);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                startEmulation();
            }
        }, 1450);
    }

    private void spinPanel() {
        panelView.setCameraDistance(12000f);
        ObjectAnimator rotation = ObjectAnimator.ofFloat(panelView, "rotationY",
                0f, 25f, 70f, 140f, 240f, 360f);
        ObjectAnimator scaleX = ObjectAnimator.ofFloat(panelView, "scaleX",
                1f, 1.02f, 1.05f, 1.07f, 1.05f, 1f);
        ObjectAnimator scaleY = ObjectAnimator.ofFloat(panelView, "scaleY",
                1f, 1.02f, 1.05f, 1.07f, 1.05f, 1f);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(rotation, scaleX, scaleY);
        set.setDuration(1000);
        set.start();
    }

    private void zoomPanel() {
        ObjectAnimator scaleX = ObjectAnimator.ofFloat(panelView, "scaleX", 1f, 6.5f);
        ObjectAnimator scaleY = ObjectAnimator.ofFloat(panelView, "scaleY", 1f, 6.5f);
        ObjectAnimator alpha = ObjectAnimator.ofFloat(panelView, "alpha", 1f, 0f);
        AnimatorSet set = new AnimatorSet();
        set.playTogether(scaleX, scaleY, alpha);
        set.setDuration(450);
        set.setInterpolator(new AccelerateInterpolator(1.4f));
        set.start();
    }

    private void startEmulation() {
        File cue = cueFile();
        if (cue == null || !cue.isFile()) {
            resetLaunchVisuals();
            setStatus(getString(R.string.ps1_error_prefix) + "ایمج دیسک پیدا نشد");
            syncDownloadState();
            return;
        }
        if (!AndroidHostInterface.hasInstance())
            prepare();
        Intent intent = new Intent(this, EmulationActivity.class);
        intent.putExtra("bootPath", cue.getAbsolutePath());
        intent.putExtra("resumeState", false);
        startActivity(intent);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                resetLaunchVisuals();
            }
        }, 200);
    }

    private void resetLaunchVisuals() {
        launching = false;
        panelView.setRotationY(0f);
        panelView.setScaleX(1f);
        panelView.setScaleY(1f);
        panelView.setAlpha(1f);
        suggestView.animate().alpha(1f).translationY(0f).setDuration(350);
        brandFooterView.animate().alpha(1f).setDuration(350);
        for (Spark spark : sparks) {
            if (!spark.extra)
                continue;
            spark.view.setVisibility(View.GONE);
            if (spark.animator != null)
                spark.animator.cancel();
            spark.animator = sparkAnimation(spark.view, 6000, spark.delay);
            spark.animator.start();
        }
    }

    private void setupSparks() {
        sparksHost.post(new Runnable() {
            @Override
            public void run() {
                int width = sparksHost.getWidth();
                int height = sparksHost.getHeight();
                float[] lefts = {0.15f, 0.38f, 0.62f, 0.84f, 0.27f,
                        0.08f, 0.30f, 0.52f, 0.76f, 0.92f, 0.22f, 0.60f,
                        0.45f, 0.12f, 0.36f, 0.58f, 0.80f, 0.95f, 0.20f,
                        0.50f, 0.72f, 0.06f, 0.42f, 0.88f};
                long[] delays = {0, 1500, 3000, 4300, 5100, 400, 900, 1300, 1800, 2200,
                        2700, 3100, 3600, 200, 500, 800, 1100, 1400, 1700, 2000,
                        2300, 2600, 2900, 3200};
                for (int i = 0; i < lefts.length; i++) {
                    View view = new View(GameLauncherActivity.this);
                    view.setBackgroundResource(R.drawable.ps1_spark);
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                            (int) dp(5), (int) dp(5));
                    lp.gravity = Gravity.TOP | Gravity.START;
                    lp.leftMargin = (int) (width * lefts[i]);
                    lp.topMargin = (int) Math.max(0, height - dp(12));
                    view.setLayoutParams(lp);
                    boolean extra = i >= 5;
                    if (extra)
                        view.setVisibility(View.GONE);
                    sparksHost.addView(view);
                    Spark spark = new Spark(view, extra, delays[i]);
                    spark.animator = sparkAnimation(view, 6000, delays[i]);
                    spark.animator.start();
                    sparks.add(spark);
                }
            }
        });
    }

    private Animator sparkAnimation(View view, long duration, long startDelay) {
        PropertyValuesHolder alpha = PropertyValuesHolder.ofKeyframe("alpha",
                Keyframe.ofFloat(0f, 0f),
                Keyframe.ofFloat(0.2f, 0.95f),
                Keyframe.ofFloat(0.55f, 0.95f),
                Keyframe.ofFloat(0.88f, 0.8f),
                Keyframe.ofFloat(1f, 0f));
        PropertyValuesHolder translation = PropertyValuesHolder.ofKeyframe("translationY",
                Keyframe.ofFloat(0f, 0f),
                Keyframe.ofFloat(0.55f, -dp(260)),
                Keyframe.ofFloat(1f, -dp(420)));
        ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder(view, alpha, translation);
        animator.setDuration(duration);
        animator.setStartDelay(startDelay);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        return animator;
    }

    private void setupAmbientAnimations() {
        addAmbient(ObjectAnimator.ofFloat(blob1, "translationX", 0f, dp(45)), 10000, true);
        addAmbient(ObjectAnimator.ofFloat(blob1, "translationY", 0f, dp(75)), 10000, true);
        addAmbient(ObjectAnimator.ofFloat(blob1, "scaleX", 1f, 1.18f), 10000, true);
        addAmbient(ObjectAnimator.ofFloat(blob1, "scaleY", 1f, 1.18f), 10000, true);
        addAmbient(ObjectAnimator.ofFloat(blob2, "translationX", 0f, -dp(35)), 12000, true);
        addAmbient(ObjectAnimator.ofFloat(blob2, "translationY", 0f, -dp(85)), 12000, true);
        addAmbient(ObjectAnimator.ofFloat(blob2, "scaleX", 1f, 1.12f), 12000, true);
        addAmbient(ObjectAnimator.ofFloat(blob2, "scaleY", 1f, 1.12f), 12000, true);
        addAmbient(ObjectAnimator.ofFloat(blob3, "translationX", 0f, dp(35)), 8500, true);
        addAmbient(ObjectAnimator.ofFloat(blob3, "translationY", 0f, -dp(60)), 8500, true);
        addAmbient(ObjectAnimator.ofFloat(blob3, "scaleX", 1f, 1.22f), 8500, true);
        addAmbient(ObjectAnimator.ofFloat(blob3, "scaleY", 1f, 1.22f), 8500, true);
        addBlobColor(blob1, 9000, "#fb923c", "#6d5efc");
        addBlobColor(blob2, 11000, "#fb7185", "#22d3ee");
        addBlobColor(blob3, 7000, "#fbbf24", "#a78bfa");
    }

    private void addBlobColor(final View view, long duration, String... colors) {
        final GradientDrawable drawable = (GradientDrawable) view.getBackground().mutate();
        Integer[] values = new Integer[colors.length];
        for (int i = 0; i < colors.length; i++)
            values[i] = Color.parseColor(colors[i]);
        ValueAnimator animator = ValueAnimator.ofObject(new ArgbEvaluator(), (Object[]) values);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                int color = (Integer) animation.getAnimatedValue() & 0x00ffffff;
                drawable.setColors(new int[]{
                        color | 0xb6000000, color | 0x66000000, color});
            }
        });
        addAmbient(animator, duration, true);
    }

    private void addAmbient(ValueAnimator animator, long duration, boolean reverse) {
        animator.setDuration(duration);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        if (reverse)
            animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.start();
        ambientAnimators.add(animator);
    }

    private void startWordAnimations(TextView[] words) {
        for (int i = 0; i < words.length; i++) {
            PropertyValuesHolder alpha = PropertyValuesHolder.ofKeyframe("alpha",
                    Keyframe.ofFloat(0f, 0f),
                    Keyframe.ofFloat(0.16f, 1f),
                    Keyframe.ofFloat(0.58f, 1f),
                    Keyframe.ofFloat(0.76f, 0f),
                    Keyframe.ofFloat(1f, 0f));
            PropertyValuesHolder translation = PropertyValuesHolder.ofKeyframe("translationY",
                    Keyframe.ofFloat(0f, dp(12)),
                    Keyframe.ofFloat(0.16f, 0f),
                    Keyframe.ofFloat(0.58f, 0f),
                    Keyframe.ofFloat(0.76f, -dp(10)),
                    Keyframe.ofFloat(1f, dp(12)));
            PropertyValuesHolder scaleX = PropertyValuesHolder.ofKeyframe("scaleX",
                    Keyframe.ofFloat(0f, 0.9f),
                    Keyframe.ofFloat(0.16f, 1f),
                    Keyframe.ofFloat(0.58f, 1f),
                    Keyframe.ofFloat(0.76f, 0.97f),
                    Keyframe.ofFloat(1f, 0.9f));
            PropertyValuesHolder scaleY = PropertyValuesHolder.ofKeyframe("scaleY",
                    Keyframe.ofFloat(0f, 0.9f),
                    Keyframe.ofFloat(0.16f, 1f),
                    Keyframe.ofFloat(0.58f, 1f),
                    Keyframe.ofFloat(0.76f, 0.97f),
                    Keyframe.ofFloat(1f, 0.9f));
            ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder(words[i],
                    alpha, translation, scaleX, scaleY);
            animator.setDuration(12000);
            animator.setStartDelay(i * 550L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.start();
            wordAnimators.add(animator);
        }
    }

    private String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) {
            long mb = Math.round(bytes / (1024.0 * 1024.0));
            return toFa(String.valueOf(mb)) + " مگابایت";
        }
        if (bytes >= 1024L) {
            long kb = Math.round(bytes / 1024.0);
            return toFa(String.valueOf(kb)) + " کیلوبایت";
        }
        return toFa(String.valueOf(bytes)) + " بایت";
    }

    private String toFa(String value) {
        if (value == null)
            return "";
        char[] chars = value.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            switch (chars[i]) {
                case '0': chars[i] = '۰'; break;
                case '1': chars[i] = '۱'; break;
                case '2': chars[i] = '۲'; break;
                case '3': chars[i] = '۳'; break;
                case '4': chars[i] = '۴'; break;
                case '5': chars[i] = '۵'; break;
                case '6': chars[i] = '۶'; break;
                case '7': chars[i] = '۷'; break;
                case '8': chars[i] = '۸'; break;
                case '9': chars[i] = '۹'; break;
                default: break;
            }
        }
        return new String(chars);
    }

    private float dp(float value) {
        return android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP,
                value, getResources().getDisplayMetrics());
    }

    /** Background downloads keep running, but must never touch destroyed views. */
    private boolean uiAlive() {
        return !isFinishing() && !isDestroyed();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        exitCloseRunnable = null;
        for (Animator animator : ambientAnimators)
            animator.cancel();
        for (Animator animator : wordAnimators)
            animator.cancel();
        for (Spark spark : sparks) {
            if (spark.animator != null)
                spark.animator.cancel();
        }
        // The foreground service keeps the download (and its notification) alive
        // after leaving the launcher. If the process is killed, the partial file
        // is resumed on the next launch instead of starting from zero again.
        super.onDestroy();
    }
}
