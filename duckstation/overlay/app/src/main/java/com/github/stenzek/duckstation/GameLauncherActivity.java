package com.github.stenzek.duckstation;
import android.Manifest;
import android.app.AlertDialog;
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
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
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
import androidx.preference.PreferenceManager;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
/**
 * نقطهٔ ورود بستهٔ بازی: دیتا و بایوس را دریافت میکند، آنها را نصب میکند،
 * ایمج دیسک را آماده میسازد و سپس شبیهساز را اجرا میکند. تمام رابط کاربری
 * صرفنظر از زبان دستگاه فارسی است.
 */
public class GameLauncherActivity extends AppCompatActivity {
    private static final int REQUEST_STORAGE = 1;
    private static final int REQUEST_NOTIFICATIONS = 4;
    private static final int REQUEST_PICK_OBB = 1001;
    private static final int REQUEST_PICK_BIOS = 1002;
    private static final String POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";
    private static final String BIOS_URL =
            "https://github.com/3xmadmad2110/ps1app/releases/download/share-bios/bios-pack.zip";
    // قفل برنامه فقط با نگه‌داشتن طولانی دکمهٔ کافه بازار و رمز صحیح، آن هم
    // به‌صورت محلی روی همین نصب باز می‌شود؛ فایل APK همچنان قفل‌شده می‌ماند.
    private static final String KEY_APP_LOCK_DEVICE_BYPASS = "ps1_app_lock_device_bypass";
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
    private FrameLayout coverFrame;
    private GlassGlareView coverGlare;
    private TextView gameNameView;
    private TextView gameNameFaView;
    private Button playButton;
    private Button downloadButton;
    private Button settingsButton;
    private Button manualButton;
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
    private TextView detailTitleFa;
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
    private View manualScrim;
    private LinearLayout manualSheet;
    private TextView manualObbStatus;
    private TextView manualBiosStatus;
    private TextView manualLinkValue;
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
    // تنظیمات گرافیک
    private Button[] graphicsButtons;
    // دادههای بازیها
    // فهرست واقعی بازی‌های منتشرشده از سایت/پنل
    private final List<StoreGame> storeGames = new ArrayList<>();
    private final java.util.LinkedHashMap<String, Integer> storePlatformColors = new java.util.LinkedHashMap<>();
    private android.widget.EditText storeSearch;
    private LinearLayout storeFilterRow;
    private String storePlatformFilter = "";
    private int storeBadgeSizeDp = 40;
    private boolean storeLoading;
    private boolean storeLoadFailed;
    // آیا صفحهٔ جزئیات از فروشگاه باز شده است؟ اگر بله، بستن آن باید به
    // فروشگاه برگردد نه به صفحهٔ اصلی.
    private boolean detailFromStore;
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
    // BIOS import + disc extraction are heavy (hundreds of MB). They run on a
    // worker thread so the launcher never freezes and Android never shows an ANR.
    private static volatile boolean setupInProgress;
    private Thread setupThread;
    private boolean launching;
    private boolean menuOpen;
    private boolean notificationPermissionRequested;
    private boolean pendingDownloadStart;
    // اگر همهٔ داده‌ها از قبل روی دستگاه باشد و فقط نصب بایوس مانده باشد،
    // یک‌بار به‌طور خودکار ادامه می‌دهیم تا کاربر دوباره دکمهٔ دریافت را نبیند.
    private boolean localSetupAutoStarted;
    private final Handler handler = new Handler();
    private final List<Spark> sparks = new ArrayList<>();
    private final List<Animator> ambientAnimators = new ArrayList<>();
    private final List<Animator> wordAnimators = new ArrayList<>();
    private final List<Animator> suggestionAnimators = new ArrayList<>();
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
        // Force LTR layout direction to prevent RTL mirroring of gamepad/touchpad controls
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        // زبان شبیهساز قبل از باز شدن هر صفحهای روی فارسی ثابت میشود.
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit().putString("Main/Language", "fa-IR").apply();
        SiteConfig.refresh(this);
        SiteConfig.refreshGameConfig(this, getString(R.string.ps1_game_slug),
                () -> {
                    if (isFinishing() || isDestroyed()) return;
                    addUpdateButtonIfAvailable();
                    maybeShowAppUpdate();
                });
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
        setPersianName(gameNameFaView, BuildConfig.GAME_NAME_FA);
        setStatus(getString(R.string.ps1_status_need_data));
        setupLauncherButtons();
        setupNetplayButton();
        setupPadButton();
        setupUpdateUi();
        setupMenu();
        setupOverlays();
        setupRating();
        loadStoreGames();
        setupSparks();
        setupAmbientAnimations();
        setupCoverEffects();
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
        coverFrame = findViewById(R.id.ps1_cover_click);
        gameNameView = findViewById(R.id.ps1_game_name);
        gameNameFaView = findViewById(R.id.ps1_game_name_fa);
        playButton = findViewById(R.id.ps1_btn_play);
        downloadButton = findViewById(R.id.ps1_btn_download);
        settingsButton = findViewById(R.id.ps1_btn_settings);
        manualButton = findViewById(R.id.ps1_btn_manual);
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
        detailTitleFa = findViewById(R.id.ps1_detail_title_fa);
        detailMetas = new TextView[]{
                findViewById(R.id.ps1_detail_meta1), findViewById(R.id.ps1_detail_meta2),
                findViewById(R.id.ps1_detail_meta3), findViewById(R.id.ps1_detail_meta4)};
        detailDesc = findViewById(R.id.ps1_detail_desc);
        detailBazaar = findViewById(R.id.ps1_detail_bazaar);
        storeView = findViewById(R.id.ps1_store);
        storeGrid = findViewById(R.id.ps1_store_grid);
        storeEmpty = findViewById(R.id.ps1_store_empty);
        storeRetry = findViewById(R.id.ps1_store_retry);
        manualScrim = findViewById(R.id.ps1_manual_scrim);
        manualSheet = findViewById(R.id.ps1_manual_sheet);
        manualObbStatus = findViewById(R.id.ps1_manual_obb_status);
        manualBiosStatus = findViewById(R.id.ps1_manual_bios_status);
        manualLinkValue = findViewById(R.id.ps1_manual_link_value);
        storeSearch = findViewById(R.id.ps1_store_search);
        storeFilterRow = findViewById(R.id.ps1_store_filter_row);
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
    private void setupCoverEffects() {
        if (coverFrame == null)
            return;
        coverFrame.setClipToOutline(true);
        coverGlare = new GlassGlareView(this);
        coverFrame.addView(coverGlare, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // Small "tap" hint that appears with the light sweep.
        final TextView hint = new TextView(this);
        hint.setText(R.string.ps1_tap_hint);
        hint.setTextColor(0xF2FFFFFF);
        hint.setTextSize(10f);
        hint.setGravity(Gravity.CENTER);
        hint.setBackgroundResource(R.drawable.ps1_hint_pill);
        hint.setPadding((int) dp(10), (int) dp(4), (int) dp(10), (int) dp(4));
        hint.setAlpha(0f);
        hint.setClickable(false);
        hint.setFocusable(false);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hintLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        hintLp.bottomMargin = (int) dp(10);
        hint.setLayoutParams(hintLp);
        coverFrame.addView(hint);
        ObjectAnimator hintAnimator = ObjectAnimator.ofPropertyValuesHolder(hint,
                PropertyValuesHolder.ofKeyframe("alpha",
                        Keyframe.ofFloat(0f, 0f),
                        Keyframe.ofFloat(0.62f, 0f),
                        Keyframe.ofFloat(0.72f, 1f),
                        Keyframe.ofFloat(0.9f, 1f),
                        Keyframe.ofFloat(1f, 0f)));
        hintAnimator.setDuration(5400L);
        hintAnimator.setRepeatCount(ValueAnimator.INFINITE);
        hintAnimator.start();
        ambientAnimators.add(hintAnimator);
        // Press feedback: the card lifts in slightly on touch and the light
        // ripple follows the finger.
        coverFrame.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.animate().scaleX(0.972f).scaleY(0.972f)
                                .setDuration(110L)
                                .setInterpolator(new AccelerateInterpolator())
                                .start();
                        if (coverGlare != null) {
                            coverGlare.playRipple(
                                    event.getX() - v.getPaddingLeft(),
                                    event.getY() - v.getPaddingTop());
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.animate().scaleX(1f).scaleY(1f)
                                .setDuration(230L)
                                .setInterpolator(new AccelerateDecelerateInterpolator())
                                .start();
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }
    private void setupMenu() {
        // نسخه اپ — اولین آیتم منو همبرگری
        android.widget.TextView verItem = new android.widget.TextView(this);
        verItem.setText("farsipsx — نسخه " + BuildConfig.VERSION_NAME);
        verItem.setTextSize(13);
        verItem.setTypeface(null, android.graphics.Typeface.BOLD);
        verItem.setTextColor(0xFFFFD76A);
        verItem.setGravity(android.view.Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams verLp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        verLp.bottomMargin = (int) (10 * getResources().getDisplayMetrics().density + 0.5f);
        drawerView.addView(verItem, 0, verLp);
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
        findViewById(R.id.ps1_btn_manual).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showManualSheet();
            }
        });
        findViewById(R.id.ps1_menu_store).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
                showOverlay(storeView);
                ensureStorePlatformFilterUi();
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
                if (detailFromStore) {
                    detailFromStore = false;
                    showOverlay(storeView);
                } else {
                    hideOverlay(detailView);
                }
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
        setupManualSheet();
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
        findViewById(R.id.ps1_contact_instagram).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMessenger(SiteConfig.instagramUrl(GameLauncherActivity.this));
            }
        });
        findViewById(R.id.ps1_contact_youtube).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMessenger(SiteConfig.youtubeUrl(GameLauncherActivity.this));
            }
        });
        findViewById(R.id.ps1_contact_aparat).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMessenger(SiteConfig.aparatUrl(GameLauncherActivity.this));
            }
        });
        updateContactLinks();
    }
    private void updateContactLinks() {
        updateContactLabel(R.id.ps1_contact_tg_id, SiteConfig.telegramId(this));
        updateContactLabel(R.id.ps1_contact_bale_id, SiteConfig.baleId(this));
        updateContactLabel(R.id.ps1_contact_instagram_id, SiteConfig.instagramId(this));
        updateContactLabel(R.id.ps1_contact_youtube_id, SiteConfig.youtubeId(this));
        updateContactLabel(R.id.ps1_contact_aparat_id, SiteConfig.aparatId(this));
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
    private void setupManualSheet() {
        if (manualSheet == null) return;
        View close = findViewById(R.id.ps1_manual_close);
        if (close != null) close.setOnClickListener(v -> hideManualSheet());
        if (manualScrim != null) manualScrim.setOnClickListener(v -> hideManualSheet());
        View pickObb = findViewById(R.id.ps1_manual_pick_obb);
        if (pickObb != null) pickObb.setOnClickListener(v -> pickFile(REQUEST_PICK_OBB));
        View pickBios = findViewById(R.id.ps1_manual_pick_bios);
        if (pickBios != null) pickBios.setOnClickListener(v -> pickFile(REQUEST_PICK_BIOS));
        View openLink = findViewById(R.id.ps1_manual_open_link);
        if (openLink != null) openLink.setOnClickListener(v -> {
            String url = SiteConfig.manualDataUrl(GameLauncherActivity.this);
            if (url == null || url.trim().isEmpty()) {
                showToast(getString(R.string.ps1_manual_no_link));
            } else {
                openUrl(url.trim());
            }
        });
    }
    private void showManualSheet() {
        if (manualSheet == null) return;
        refreshManualSheetState();
        showOverlay(manualSheet);
        if (manualScrim != null) manualScrim.setVisibility(View.VISIBLE);
    }
    private void hideManualSheet() {
        if (manualSheet == null) return;
        hideOverlay(manualSheet);
        if (manualScrim != null) manualScrim.setVisibility(View.GONE);
    }
    private void refreshManualSheetState() {
        String link = SiteConfig.manualDataUrl(this);
        if (manualLinkValue != null) {
            manualLinkValue.setText((link == null || link.trim().isEmpty())
                    ? getString(R.string.ps1_manual_no_link) : link.trim());
        }
        File obb = obbFile();
        boolean obbOk = false;
        if (obb != null && obb.isFile() && obb.length() > 0L) {
            try { ObbData.readMeta(obb, getPackageName()); obbOk = true; } catch (Exception ignored) {}
        }
        if (manualObbStatus != null) {
            manualObbStatus.setText(obbOk
                    ? ("???? ????: ????? (" + obb.getName() + ")")
                    : getString(R.string.ps1_manual_obb_status));
        }
        if (manualBiosStatus != null) {
            manualBiosStatus.setText(biosReady()
                    ? "???? ?????: ?????"
                    : getString(R.string.ps1_manual_bios_status));
        }
    }
    private void pickFile(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, getString(R.string.ps1_manual_title)), requestCode);
    }
    private void importManualObb(final Uri uri) {
        final File target = obbFile();
        if (target == null) { showToast(getString(R.string.ps1_manual_obb_bad)); return; }
        if (manualObbStatus != null) manualObbStatus.setText(getString(R.string.ps1_manual_importing));
        new Thread(new Runnable() {
            @Override
            public void run() {
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                File tmp = new File(target.getAbsolutePath() + ".manual.tmp");
                boolean ok = false;
                String err = null;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                     java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
                    if (in == null) throw new Exception("no input");
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                } catch (Exception e) { err = e.getMessage(); }
                if (err == null) {
                    try {
                        ObbData.readMeta(tmp, getPackageName());
                        if (target.exists()) target.delete();
                        ok = tmp.renameTo(target) || copyFile(tmp, target);
                        if (ok) try { tmp.delete(); } catch (Exception ignored) {}
                    } catch (Exception e) {
                        err = e.getMessage();
                        try { tmp.delete(); } catch (Exception ignored) {}
                    }
                } else {
                    try { tmp.delete(); } catch (Exception ignored) {}
                }
                final boolean finalOk = ok;
                final String finalErr = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (finalOk) {
                            showToast(getString(R.string.ps1_manual_obb_ok));
                            refreshManualSheetState();
                            if (!busy && !setupInProgress) {
                                // If BIOS is already ready, this will extract the OBB and finish setup.
                                maybeStartLocalSetup();
                            }
                            refreshState();
                        } else {
                            showToast(getString(R.string.ps1_manual_obb_bad) + (finalErr != null ? (": " + finalErr) : ""));
                            refreshManualSheetState();
                        }
                    }
                });
            }
        }, "ps1-manual-obb").start();
    }
    private boolean copyFile(File src, File dst) {
        try (java.io.InputStream in = new java.io.FileInputStream(src);
             java.io.OutputStream out = new java.io.FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            return true;
        } catch (Exception e) { return false; }
    }
    private void importManualBios(final Uri uri) {
        if (manualBiosStatus != null) manualBiosStatus.setText(getString(R.string.ps1_manual_importing));
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String err = null;
                try {
                    java.io.ByteArrayOutputStream os = new java.io.ByteArrayOutputStream();
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new Exception("no input");
                        byte[] buf = new byte[64 * 1024];
                        int n; int total = 0;
                        while ((n = in.read(buf)) > 0) {
                            os.write(buf, 0, n);
                            total += n;
                            if (total > 8 * 1024 * 1024) throw new Exception("file too large");
                        }
                    }
                    byte[] bytes = os.toByteArray();
                    // Try as a raw BIOS image first.
                    if (!AndroidHostInterface.hasInstance()) {
                        AndroidHostInterface.createInstance(getApplicationContext());
                    }
                    String result = null;
                    if (AndroidHostInterface.hasInstance()) {
                        result = AndroidHostInterface.getInstance().importBIOSImage(bytes);
                    }
                    if (result != null) {
                        ok = true;
                    } else {
                        // Try as a ZIP pack (same as auto-downloaded bios-pack.zip).
                        File tmp = new File(getFilesDir(), "manual-bios.zip");
                        try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) { out.write(bytes); }
                        BiosInstaller.Result r = BiosInstaller.install(tmp);
                        try { tmp.delete(); } catch (Exception ignored) {}
                        ok = r != null && r.imported > 0;
                        if (!ok) err = "not a valid BIOS image or pack";
                    }
                } catch (Exception e) { err = e.getMessage(); }
                final boolean finalOk = ok;
                final String finalErr = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (finalOk) {
                            showToast(getString(R.string.ps1_manual_bios_ok));
                            refreshManualSheetState();
                            if (!busy && !setupInProgress) {
                                // If OBB is already present, extract/setup now.
                                maybeStartLocalSetup();
                            }
                            refreshState();
                        } else {
                            showToast(getString(R.string.ps1_manual_bios_bad) + (finalErr != null ? (": " + finalErr) : ""));
                            refreshManualSheetState();
                        }
                    }
                });
            }
        }, "ps1-manual-bios").start();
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
        for (Animator animator : suggestionAnimators)
            animator.cancel();
        suggestionAnimators.clear();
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
            startSuggestionBreath(card, i * 800L);
        }
    }
    /**
     * Suggested games breathe very softly: only the card outline warms up a
     * little, with a staggered start, so it never competes with the main card.
     */
    private void startSuggestionBreath(final View card, long startDelay) {
        if (!(card.getBackground() instanceof GradientDrawable))
            return;
        final GradientDrawable border = (GradientDrawable) card.getBackground().mutate();
        final ArgbEvaluator evaluator = new ArgbEvaluator();
        // Preview base uses rgba(251,191,36,.18) over the card fill; the
        // staggered breath lifts it to .30. Much softer than the main card.
        border.setStroke((int) dp(1), 0xFF434034);
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(4600L);
        animator.setStartDelay(startDelay);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float f = (Float) animation.getAnimatedValue();
                border.setStroke((int) dp(1),
                        (Integer) evaluator.evaluate(f, 0xFF434034, 0xFF5E5231));
            }
        });
        animator.start();
        suggestionAnimators.add(animator);
    }
    private void loadStorePlatformConfig() {
        storePlatformColors.clear();
        storeBadgeSizeDp = SiteConfig.platformBadgeSizeDp(this);
        final String json = SiteConfig.platformsJson(this);
        try {
            if (json != null && !json.trim().isEmpty()) {
                org.json.JSONArray arr = new org.json.JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String name = o.optString("name", "").trim();
                    String color = o.optString("color", "#0EA5A4").trim();
                    if (name.isEmpty()) continue;
                    int parsed;
                    try { parsed = android.graphics.Color.parseColor(color); }
                    catch (Exception e) { parsed = android.graphics.Color.parseColor("#0EA5A4"); }
                    storePlatformColors.put(name, parsed);
                }
            }
        } catch (Exception ignored) {}
        if (storePlatformColors.isEmpty())
            storePlatformColors.put("PS1", android.graphics.Color.parseColor("#2563EB"));
    }
    private String lastFilterSignature;
    private void ensureStorePlatformFilterUi() {
        loadStorePlatformConfig();
        final String sig = filterSignature();
        // چیپ‌ها فقط وقتی بازسازی میشوند که فهرست پلتفرمها واقعا عوض شده باشد
        // تا انتخاب و اسکرول کاربر با هر رندر بههم نریزد.
        if (storeFilterRow != null && !sig.equals(lastFilterSignature)) {
            lastFilterSignature = sig;
            if (storePlatformFilter != null && !storePlatformFilter.isEmpty() && !sig.contains("|" + storePlatformFilter + "|")) {
                // پلتفرم انتخابی در پنل حذف شده است؛ فیلتر خنثی میشود.
                storePlatformFilter = "";
            }
            renderStoreFilters();
        }
        if (storeSearch != null && storeSearch.getTag() == null) {
            storeSearch.setTag("watching");
            storeSearch.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(android.text.Editable s) { renderStore(); }
            });
        }
    }
    private void renderStoreFilters() {
        if (storeFilterRow == null) return;
        storeFilterRow.removeAllViews();
        addStoreFilterChip("همه", "");
        // include configured + discovered platforms
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>(storePlatformColors.keySet());
        for (StoreGame g : storeGames) {
            String p = g.platform == null ? "" : g.platform.trim();
            if (!p.isEmpty()) {
                names.add(p);
                if (!storePlatformColors.containsKey(p)) storePlatformColors.put(p, android.graphics.Color.parseColor("#0EA5A4"));
            }
        }
        for (String name : names) addStoreFilterChip(name, name);
        updateStoreFilterStyles();
    }
    /** امضای فهرست پلتفرمها؛ تغییر آن یعنی چیپها باید دوباره ساخته شوند. */
    private String filterSignature() {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>(storePlatformColors.keySet());
        for (StoreGame g : storeGames) {
            String p = g.platform == null ? "" : g.platform.trim();
            if (!p.isEmpty()) names.add(p);
        }
        return "|" + TextUtils.join("|", names) + "|";
    }
    private void addStoreFilterChip(String label, String value) {
        final TextView chip = new TextView(this);
        chip.setText(label);
        chip.setTag(value);
        chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
        chip.setPadding((int) dp(14), (int) dp(8), (int) dp(14), (int) dp(8));
        chip.setClickable(true);
        chip.setFocusable(false);
        chip.setOnClickListener(v -> {
            storePlatformFilter = value;
            updateStoreFilterStyles();
            renderStore();
        });
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd((int) dp(8));
        storeFilterRow.addView(chip, lp);
    }
    private void updateStoreFilterStyles() {
        if (storeFilterRow == null) return;
        for (int i = 0; i < storeFilterRow.getChildCount(); i++) {
            View v = storeFilterRow.getChildAt(i);
            if (!(v instanceof TextView)) continue;
            TextView chip = (TextView) v;
            String value = chip.getTag() instanceof String ? (String) chip.getTag() : "";
            boolean active = value.equals(storePlatformFilter);
            final android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(999));
            if (active) {
                bg.setColor(0xFF39A8FF);
                bg.setStroke((int) dp(1), 0xFF39A8FF);
                chip.setTextColor(0xFF061B33);
            } else {
                bg.setColor(0xFF141D2E);
                bg.setStroke((int) dp(1), 0xFF30415E);
                chip.setTextColor(0xFFD8E2F2);
            }
            chip.setBackground(bg);
        }
    }
    private int storePlatformColor(String platform) {
        if (platform != null) {
            Integer c = storePlatformColors.get(platform.trim());
            if (c != null) return c;
        }
        return android.graphics.Color.parseColor("#0EA5A4");
    }
    private static int mixColor(int color, int target, float amount) {
        float inv = 1f - amount;
        int r = Math.round(android.graphics.Color.red(color) * inv + android.graphics.Color.red(target) * amount);
        int g = Math.round(android.graphics.Color.green(color) * inv + android.graphics.Color.green(target) * amount);
        int b = Math.round(android.graphics.Color.blue(color) * inv + android.graphics.Color.blue(target) * amount);
        return android.graphics.Color.rgb(r, g, b);
    }
    private android.graphics.drawable.Drawable makePlatformBadgeDrawable(int color, int sizePx) {
        final int light = mixColor(color, 0xFFFFFFFF, 0.35f);
        final int dark = mixColor(color, 0xFF000000, 0.28f);
        final float r = sizePx;
        final float[] radii = new float[] { 0,0, r,r, 0,0, 0,0 };
        final android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[] { light, color, dark });
        shape.setCornerRadii(radii);
        shape.setStroke(Math.max(1, (int) dp(1)), 0x66FFFFFF);
        return shape;
    }
    private void attachPlatformBadge(FrameLayout frame, String platform) {
        final int size = (int) dp(storeBadgeSizeDp);
        final TextView badge = new TextView(this);
        final String label = (platform == null || platform.trim().isEmpty()) ? "PS1" : platform.trim();
        badge.setText(label);
        badge.setTextColor(0xFFFFFFFF);
        badge.setSingleLine(true);
        badge.setGravity(android.view.Gravity.CENTER);
        badge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Math.max(dp(7), size * 0.22f));
        badge.setTypeface(badge.getTypeface(), android.graphics.Typeface.BOLD);
        badge.setShadowLayer(dp(2), 0, dp(1), 0xAA000000);
        badge.setPadding(0, Math.round(size * 0.18f), Math.round(size * 0.22f), 0);
        badge.setBackground(makePlatformBadgeDrawable(storePlatformColor(label), size));
        // پایین-چپِ مطلق (نه START) تا در RTL هم مثل سایت در همان سمت بماند.
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, android.view.Gravity.BOTTOM | android.view.Gravity.LEFT);
        frame.addView(badge, lp);
    }
    private void renderStore() {
        if (storeGrid == null) return;
        ensureStorePlatformFilterUi();
        storeGrid.removeAllViews();
        final String q = (storeSearch != null && storeSearch.getText() != null)
                ? storeSearch.getText().toString().trim().toLowerCase(java.util.Locale.ROOT) : "";
        final List<StoreGame> filtered = new ArrayList<>();
        for (StoreGame g : storeGames) {
            final String hay = ((g.name == null ? "" : g.name) + " " + (g.nameFa == null ? "" : g.nameFa)).toLowerCase(java.util.Locale.ROOT);
            final boolean matchesQuery = q.isEmpty() || hay.contains(q);
            final String p = g.platform == null || g.platform.trim().isEmpty() ? "PS1" : g.platform.trim();
            final boolean matchesPlatform = storePlatformFilter.isEmpty() || storePlatformFilter.equals(p);
            if (matchesQuery && matchesPlatform) filtered.add(g);
        }
        for (int i = 0; i < filtered.size(); i++) {
            StoreGame game = filtered.get(i);
            View card = makeGameCard(game, (int) dp(158));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / 2),
                    GridLayout.spec(i % 2));
            lp.width = (int) dp(158 + 16);
            lp.height = GridLayout.LayoutParams.WRAP_CONTENT;
            lp.setMargins(0, 0, (int) dp(11), (int) dp(11));
            card.setLayoutParams(lp);
            storeGrid.addView(card);
        }
        updateStoreState(filtered.isEmpty());
    }
    private void updateStoreState(boolean filteredEmpty) {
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
        } else if (filteredEmpty) {
            storeEmpty.setText(R.string.ps1_store_empty);
            storeEmpty.setVisibility(View.VISIBLE);
            storeRetry.setVisibility(View.GONE);
        } else {
            storeEmpty.setVisibility(View.GONE);
            storeRetry.setVisibility(View.GONE);
        }
    }
    private void updateStoreState() {
        updateStoreState(storeGames.isEmpty());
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
        FrameLayout imageFrame = new FrameLayout(this);
        imageFrame.setLayoutParams(new LinearLayout.LayoutParams(width, width));
        CoverImageView image = new CoverImageView(this);
        image.setAdjustViewBounds(false);
        image.setCornerRadiusDp(10f);
        image.setImageResource(R.drawable.ps1_cover);
        CoverLoader.load(image, game.coverUrl);
        imageFrame.addView(image, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        attachPlatformBadge(imageFrame, game == null ? "PS1" : game.platform);
        TextView label = new TextView(this);
        label.setText(game == null ? "" : game.name);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(0xFFe8edf7);
        label.setTextSize(11);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = (int) dp(7);
        label.setLayoutParams(labelLp);
        card.addView(imageFrame);
        card.addView(label);
        String nameFa = game.nameFa == null ? "" : game.nameFa.trim();
        if (!nameFa.isEmpty()) {
            TextView labelFa = new TextView(this);
            labelFa.setText(nameFa);
            labelFa.setGravity(Gravity.CENTER);
            labelFa.setTextColor(0xFFfbbf24);
            labelFa.setTextSize(10);
            labelFa.setSingleLine(true);
            labelFa.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams labelFaLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            labelFaLp.topMargin = (int) dp(1);
            labelFa.setLayoutParams(labelFaLp);
            card.addView(labelFa);
        }
        return card;
    }
    private void openMainDetail() {
        detailFromStore = false;
        detailBazaarUrl = null;
        detailTitle.setText(BuildConfig.GAME_NAME);
        setPersianName(detailTitleFa, BuildConfig.GAME_NAME_FA);
        detailMetas[0].setText(R.string.ps1_detail_platform);
        detailMetas[1].setText(R.string.ps1_detail_disc);
        detailMetas[1].setTextColor(0xFFe8edf7);
        detailMetas[1].setVisibility(View.VISIBLE);
        detailMetas[2].setText(R.string.ps1_detail_year);
        detailMetas[2].setVisibility(View.VISIBLE);
        detailMetas[3].setText(R.string.ps1_detail_translated);
        detailMetas[3].setTextColor(0xFF22d3ee);
        detailMetas[3].setVisibility(View.VISIBLE);
        // Fetch description from SiteConfig (app-config) instead of build config
        String gameDesc = SiteConfig.gameDescription(this);
        detailDesc.setText(gameDesc.isEmpty() ? getString(R.string.ps1_detail_no_desc) : gameDesc);
        detailBazaar.setVisibility(View.GONE);
        detailCover.setTag(null);
        detailCover.setColorFilter(null);
        detailCover.setImageResource(R.drawable.ps1_cover);
        showOverlay(detailView);
    }
    private void openStoreDetail(StoreGame game) {
        detailFromStore = true;
        String catalogBazaarUrl = game.bazaarUrl == null ? "" : game.bazaarUrl.trim();
        detailBazaarUrl = (!catalogBazaarUrl.isEmpty() && !SiteConfig.isBazaarHome(catalogBazaarUrl))
                ? catalogBazaarUrl : SiteConfig.gameBazaarUrl(this);
        detailTitle.setText(game.name);
        setPersianName(detailTitleFa, game.nameFa);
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
                sheetView, settingsView, manualSheet, rateBox, exitView};
        for (View view : all) {
            if (view != keep)
                hideOverlay(view);
        }
        if (keep != sheetView)
            sheetScrim.setVisibility(View.GONE);
        if (keep != settingsView)
            settingsScrim.setVisibility(View.GONE);
        if (keep != manualSheet && manualScrim != null)
            manualScrim.setVisibility(View.GONE);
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
        } else if (manualSheet != null && manualSheet.getVisibility() == View.VISIBLE) {
            hideManualSheet();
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
            if (detailFromStore) {
                detailFromStore = false;
                showOverlay(storeView);
            } else {
                hideOverlay(detailView);
            }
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
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQUEST_PICK_OBB) {
            importManualObb(data.getData());
        } else if (requestCode == REQUEST_PICK_BIOS) {
            importManualBios(data.getData());
        }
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
        maybeAutoFinishLocalSetup();
    }
    /**
     * When the OBB, the extracted disc and the BIOS pack are all already on
     * disk, finish the remaining local setup (BIOS import) without making the
     * user start the download again. This never touches the network.
     */
    private void maybeAutoFinishLocalSetup() {
        if (localSetupAutoStarted || busy || launching || setupInProgress)
            return;
        if (DownloadNotificationService.activeDownloader != null)
            return;
        File obb = obbFile();
        if (obb == null || !obb.isFile())
            return;
        try {
            ObbData.readMeta(obb, getPackageName());
        } catch (Exception ignored) {
            return;
        }
        if (cueFile() == null || biosReady())
            return;
        if (!DataDownloader.isComplete(this, "ps1_bios", biosZipFile()))
            return;
        localSetupAutoStarted = true;
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (uiAlive() && !busy && !setupInProgress)
                    startDownloads();
            }
        });
    }
    private File obbFile() {
        File dir = getObbDir();
        if (dir == null)
            return null;
        // Reuse any existing OBB of this package, whatever versionCode it was
        // downloaded with. Otherwise a rebuild would move the target name and
        // throw away a half-finished download.
        File existing = ObbData.findObb(this);
        if (existing != null && existing.isFile() && existing.length() > 0L)
            return existing;
        // Stable name matching the manifest (main.1.<package>.obb). Never include
        // the versionCode here: bumping it on every rebuild orphaned partials.
        String name = "main.1." + getPackageName() + ".obb";
        String url = SiteConfig.dataUrl(this, getString(R.string.ps1_data_url));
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
        // Use hidden folder in internal storage to prevent user access to extracted game files
        return new File(getFilesDir(), ".game");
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
        if (setupInProgress) {
            // The launcher was recreated while the background setup thread was
            // still importing/extracting. Show that state and poll until it ends
            // instead of leaving dead buttons on screen.
            downloadEnabled = false;
            playEnabled = false;
            pauseEnabled = false;
            cancelEnabled = false;
            setStatus(getString(R.string.ps1_status_extracting));
            syncDownloadState();
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (uiAlive())
                        refreshState();
                }
            }, 800L);
            return;
        }
        DownloadTask running = DownloadNotificationService.activeDownloader;
        if (running != null && running.isRunning()) {
            restoreActiveDownload(running);
            return;
        }
        File obb = obbFile();
        boolean obbReady = false;
        if (obb != null && obb.isFile() && obb.length() > 0L) {
            try {
                ObbData.readMeta(obb, getPackageName());
                obbReady = true;
            } catch (Exception ignored) {
                // فایل ناقص است و باید از نقطهٔ قطع ادامه پیدا کند.
            }
        }
        boolean biosReady = AndroidHostInterface.hasInstance()
                && AndroidHostInterface.getInstance().hasAnyBIOSImages();
        boolean gameReady = cueFile() != null;
        android.util.Log.i("PS1Data", "state obb=" + obbReady + " bios=" + biosReady
                + " game=" + gameReady + " userDir=" + AndroidHostInterface.getUserDirectory());
        if (obbReady && biosReady && gameReady) {
            setStatus(getString(R.string.ps1_status_ready));
            setProgress(100, -1, -1);
            downloadEnabled = false;
            playEnabled = true;
        } else {
            // Never show 0% when bytes from an interrupted download are still on
            // disk: that made a resumable download look like it had restarted.
            if (!showPartialProgress(obb, obbReady)) {
                setStatus(getString(R.string.ps1_status_need_data));
                setProgress(0, -1, -1);
            }
            downloadEnabled = true;
            playEnabled = false;
        }
        pauseEnabled = false;
        cancelEnabled = false;
        syncDownloadState();
    }
    /** Shows the real offset of an interrupted OBB/BIOS download. */
    private boolean showPartialProgress(File obb, boolean obbReady) {
        long downloaded = 0L;
        long total = -1L;
        if (!obbReady) {
            downloaded = ChunkedDownloader.partialBytes(obb);
            total = ChunkedDownloader.partialTotal(obb);
        }
        if (downloaded <= 0L) {
            File zip = biosZipFile();
            downloaded = DataDownloader.partialBytes(this, "ps1_bios", zip);
            total = DataDownloader.partialTotal(this, "ps1_bios");
        }
        if (downloaded <= 0L)
            return false;
        if (total > 0L && downloaded > total)
            downloaded = total;
        int percent = total > 0L
                ? (int) Math.min(100L, downloaded * 100L / total) : -1;
        setStatus(getString(R.string.ps1_status_resume_partial));
        setProgress(percent, downloaded, total);
        return true;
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
        // Hide manual import button when both OBB and BIOS are ready (game ready to play)
        boolean obbReady = false;
        File obb = obbFile();
        if (obb != null && obb.isFile() && obb.length() > 0L) {
            try { ObbData.readMeta(obb, getPackageName()); obbReady = true; } catch (Exception ignored) {}
        }
        boolean biosReady = AndroidHostInterface.hasInstance() && AndroidHostInterface.getInstance().hasAnyBIOSImages();
        boolean manualReady = obbReady && biosReady;
        if (manualButton != null) {
            manualButton.setVisibility(manualReady ? View.GONE : View.VISIBLE);
        }
        playButton.setEnabled(playEnabled);
        dlgPause.setEnabled(pauseEnabled);
        dlgCancel.setEnabled(cancelEnabled);
        dlgPlay.setVisibility(playEnabled ? View.VISIBLE : View.GONE);
        // Stacked full-width buttons: only visibility changes here - sizes come
        // from the layout, never from weighted row params (those collapsed the
        // buttons to zero height in the vertical stack).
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
        if (busy || setupInProgress || !hasStoragePermissions())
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
            ObbData.readMeta(obb, getPackageName());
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
    private boolean biosReady() {
        try {
            return AndroidHostInterface.hasInstance()
                    && AndroidHostInterface.getInstance().hasAnyBIOSImages();
        } catch (Throwable t) {
            return false;
        }
    }
    /**
     * After a manual OBB/BIOS import: if both pieces are present but the game
     * has not been extracted yet, run the normal setup/extraction flow.
     * No network download is started (startDownloads() short-circuits when the
     * OBB and BIOS are already available locally).
     */
    private void maybeStartLocalSetup() {
        if (busy || setupInProgress)
            return;
        if (!AndroidHostInterface.hasInstance()) {
            if (!AndroidHostInterface.createInstance(getApplicationContext())) {
                refreshState();
                return;
            }
            AndroidHostInterface.getInstance().setContext(this);
        }
        final File obb = obbFile();
        boolean obbReady = false;
        if (obb != null && obb.isFile() && obb.length() > 0L) {
            try {
                ObbData.readMeta(obb, getPackageName());
                obbReady = true;
            } catch (Exception ignored) {
            }
        }
        final boolean biosOk = biosReady();
        final boolean gameOk = cueFile() != null;
        if (obbReady && biosOk && !gameOk) {
            // Reuse the existing flow: it will skip OBB/BIOS downloads and go
            // straight to extraction/import.
            showDownloadSheet();
            return;
        }
        refreshState();
    }
    private void startBiosDownload(String url) {
        if (!busy || setupInProgress)
            return;
        final File zip = biosZipFile();
        // If the BIOS is already installed, or the pack was fully downloaded on a
        // previous run, skip the network entirely and go straight to extraction.
        if (biosReady() || DataDownloader.isComplete(this, "ps1_bios", zip)) {
            finishSetup(zip);
            return;
        }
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
    private void finishSetup(final File biosZip) {
        if (!busy || setupInProgress)
            return;
        setupInProgress = true;
        activeDownloader = null;
        // The BIOS import and extraction can start without any network phase
        // (OBB + BIOS already cached). Arm the foreground notification anyway so
        // Android does not kill the process in the middle of the heavy import.
        if (!DownloadNotificationService.active)
            DownloadNotificationService.started(getApplicationContext(), null);
        setPhase(R.string.ps1_dlg_phase_import, biosZip.getName());
        setStatus(getString(R.string.ps1_status_importing_bios));
        setProgress(-1, -1, -1);
        syncDownloadState();
        setupThread = new Thread(new Runnable() {
            @Override
            public void run() {
                runSetup(biosZip);
            }
        }, "ps1-setup");
        setupThread.setDaemon(true);
        setupThread.start();
    }
    /** BIOS import and disc extraction, always off the UI thread. */
    private void runSetup(File biosZip) {
        try {
            if (!biosReady()) {
                if (biosZip == null || !biosZip.isFile())
                    throw new Exception("فایل بایوس پیدا نشد");
                BiosInstaller.Result result = BiosInstaller.install(biosZip);
                android.util.Log.i("PS1Data", "bios imported=" + result.imported
                        + " skipped=" + result.skipped + " dir=" + AndroidHostInterface.getUserDirectory());
            }
            if (!busy || !setupInProgress)
                return;
            final File obb = obbFile();
            if (obb == null || !obb.isFile())
                throw new Exception("دیتای بازی پیدا نشد");
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    setPhase(R.string.ps1_dlg_phase_extract, obb.getName());
                    setStatus(getString(R.string.ps1_status_extracting));
                    setProgress(-1, -1, -1);
                }
            });
            ObbData.extract(obb, gameDirectory(), new ObbData.Progress() {
                private int lastPercent = -1;
                private long lastUiReport;
                @Override
                public boolean onProgress(long copied, long total) {
                    if (!busy || !setupInProgress)
                        return false;
                    final int percent = total > 0L
                            ? (int) Math.min(100L, copied * 100L / total) : 0;
                    long now = System.currentTimeMillis();
                    if (percent == lastPercent || now - lastUiReport < 400L)
                        return true;
                    lastPercent = percent;
                    lastUiReport = now;
                    DownloadNotificationService.update(getApplicationContext(),
                            percent, copied, total, 0.0);
                    final long done = copied;
                    final long size = total;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            setProgress(percent, done, size);
                        }
                    });
                    return true;
                }
            }, getPackageName());
            if (!busy || !setupInProgress)
                return;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    onSetupFinished();
                }
            });
        } catch (final Exception e) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    setupInProgress = false;
                    setupThread = null;
                    if (!busy)
                        return;
                    onFailure(String.valueOf(e.getMessage()));
                }
            });
        }
    }
    private void onSetupFinished() {
        if (!setupInProgress)
            return;
        setupInProgress = false;
        setupThread = null;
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
        // Abort a running extraction as well as any network phase.
        setupInProgress = false;
        setupThread = null;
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
    /** Boots the game for a pre-game netplay lobby (called by NetplayLobbyDialogFragment). */
    public void launchGameForNetplay() {
        runOnUiThread(this::startEmulation);
    }
    /** Binds the fixed "بازی مولتی‌پلیر" button in the launcher layout (online flow). */
    /** PS1App: touch-pad button -> DuckStation controller settings, before the game. */
    private void setupPadButton() {
        View padButton = findViewById(R.id.ps1_btn_pad);
        if (padButton == null)
            return;
        padButton.setOnClickListener(v -> {
            try {
                startActivity(new Intent(GameLauncherActivity.this, ControllerSettingsActivity.class));
            } catch (Throwable ignored) {
            }
        });
    }

    private void setupNetplayButton() {
        try {
            final Button netBtn = findViewById(R.id.ps1_btn_netplay);
            if (netBtn == null)
                return;
            netBtn.setOnClickListener(v -> {
                try {
                    android.os.Bundle args = new android.os.Bundle();
                    args.putString("game", BuildConfig.GAME_NAME);
                    NetplayOnlineFlowDialogFragment flow = new NetplayOnlineFlowDialogFragment();
                    flow.setArguments(args);
                    flow.show(getSupportFragmentManager(), "NetplayFlow");
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }
    // ------------------------------------------------------------------ update
    // PS1App: in-app update — replaces only the APK. The game data (OBB) and
    // BIOS are never touched, so every app version stays compatible with the
    // already-downloaded data.
    // PS1App: guard so a completed download only triggers one install attempt
    private boolean mInstallLaunched;
    // PS1App: download progress window + polling
    private android.app.ProgressDialog mUpdateDlg;
    private long mUpdateDlId = -1;
    private boolean mUpdatePolling;
    private final Runnable mUpdatePoller = new Runnable() {
        @Override
        public void run() {
            if (!mUpdatePolling)
                return;
            pollUpdateProgress();
            handler.postDelayed(this, 500);
        }
    };
    private final android.content.BroadcastReceiver updateReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, Intent intent) {
            long id = getSharedPreferences("farsipsx_update", MODE_PRIVATE).getLong("dl_id", -1);
            if (android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
                long done = intent.getLongExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (done == id && id >= 0) {
                    mUpdateDlId = id;
                    pollUpdateProgress();
                }
            }
        }
    };
    /** Update pending? Returns the update URL or null. */
    private String pendingUpdateUrl() {
        String url = SiteConfig.gameUpdateUrl(this);
        String ver = SiteConfig.gameUpdateVersion(this);
        if (url == null || url.trim().isEmpty() || ver == null || ver.trim().isEmpty())
            return null;
        if (!UpdateVersion.isNewer(ver, BuildConfig.VERSION_NAME))
            return null;
        return url.trim();
    }
    private boolean pendingUpdateForced() {
        return pendingUpdateUrl() != null && SiteConfig.gameUpdateForce(this);
    }
    private boolean updateDeclined() {
        String ver = SiteConfig.gameUpdateVersion(this);
        return getSharedPreferences("farsipsx_update", MODE_PRIVATE)
                .getBoolean("declined_" + ver, false);
    }
    private void setupUpdateUi() {
        android.util.Log.i("PS1Update", "setupUpdateUi: receiver + button + check");
        try {
            registerReceiver(updateReceiver,
                    new android.content.IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE));
            registerReceiver(installReceiver,
                    new android.content.IntentFilter(INSTALL_RESULT_ACTION));
        } catch (Throwable ignored) {
        }
        addUpdateButtonIfAvailable();
        maybeShowAppUpdate();
    }
    /** Small download-arrow button under the settings button when an update exists. */
    private void addUpdateButtonIfAvailable() {
        try {
            String url = pendingUpdateUrl();
            LinearLayout panel = (LinearLayout) findViewById(R.id.ps1_panel);
            Button settings = findViewById(R.id.ps1_btn_settings);
            if (panel == null || settings == null) return;
            View previous = panel.findViewWithTag("ps1_update_btn");
            if (previous != null) panel.removeView(previous);
            if (url == null) return;
            String ver = SiteConfig.gameUpdateVersion(this).trim();
            String verTxt = ver.isEmpty() ? "آپدیت نسخه جدید" : "آپدیت نسخه جدید (" + ver + ")";
            Button ub = new Button(this);
            ub.setTag("ps1_update_btn");
            ub.setText("⬇ " + verTxt);
            ub.setAllCaps(false);
            ub.setTextColor(0xFF06231E);
            ub.setTextSize(13);
            ub.setTypeface(null, android.graphics.Typeface.BOLD);
            ub.setBackgroundResource(R.drawable.ps1_btn_green);
            ub.setOnClickListener(v -> startUpdateDownload(url));
            // هم‌اندازهٔ دقیق دکمهٔ تنظیمات (کپی هندسه از خودش)
            android.widget.LinearLayout.LayoutParams slp =
                    (android.widget.LinearLayout.LayoutParams) settings.getLayoutParams();
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                    slp.width, slp.height);
            lp.topMargin = slp.topMargin;
            int idx = panel.indexOfChild(settings) + 1;
            panel.addView(ub, idx, lp);
        } catch (Throwable ignored) {
        }
    }
    /** Update dialog: optional (now / later) or forced (blocking) per the panel. */
    private AlertDialog mUpdatePrompt;
    private String mPromptKey;
    private void maybeShowAppUpdate() {
        try {
            String url = pendingUpdateUrl();
            android.util.Log.i("PS1Update", "maybeShowAppUpdate: url=" + (url == null ? "null" : "set") + " force=" + pendingUpdateForced() + " ver=" + SiteConfig.gameUpdateVersion(this));
            boolean force = pendingUpdateForced();
            String key = url + "|" + SiteConfig.gameUpdateVersion(this) + "|" + force;
            if (mUpdatePrompt != null && mUpdatePrompt.isShowing()) {
                if (url != null && key.equals(mPromptKey)) return;
                mUpdatePrompt.dismiss();
            }
            if (url == null || mUpdatePolling || mInstallLaunched) return;
            if (!force && updateDeclined()) return;
            String ver = SiteConfig.gameUpdateVersion(this).trim();
            String verTxt = ver.isEmpty() ? "نسخه جدید" : "نسخه جدید (" + ver + ")";
            AlertDialog.Builder b = new AlertDialog.Builder(this);
            b.setTitle("آپدیت در دسترس است");
            b.setMessage(verTxt + " آماده است."
                    + "\nدیتا و OBB بازی دست‌نخورده می‌مانند."
                    + (force ? "\n\nبرای ادامه باید آپدیت نصب شود."
                             : "\n\nالان نصب می‌کنید؟"));
            b.setCancelable(!force);
            b.setPositiveButton("نصب آپدیت", (d, w) -> startUpdateDownload(url));
            if (!force) {
                b.setNegativeButton("بعداً", (d, w) ->
                        getSharedPreferences("farsipsx_update", MODE_PRIVATE)
                                .edit().putBoolean("declined_" + ver, true).apply());
            }
            mPromptKey = key;
            mUpdatePrompt = b.show();
        } catch (Throwable ignored) {
        }
    }
    private void startUpdateDownload(String url) {
        if (url == null || !url.equals(pendingUpdateUrl()) || mUpdatePolling) return;
        android.util.Log.i("PS1Update", "startUpdateDownload: " + url);
        try {
            android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            android.app.DownloadManager.Request req =
                    new android.app.DownloadManager.Request(android.net.Uri.parse(url));
            req.setTitle("farsipsx — آپدیت بازی");
            req.setDescription("دانلود نسخه جدید — دیتا حفظ می‌شود");
            req.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            // PS1App: keep the APK in app-private storage - Play Protect
            // heuristics flag apps that drop installable APKs into the
            // shared Downloads folder
            java.io.File previous = new java.io.File(getExternalFilesDir(null), "update.apk");
            if (previous.exists() && !previous.delete())
                throw new java.io.IOException("Cannot replace old update");
            req.setDestinationInExternalFilesDir(this, null, "update.apk");
            long id = dm.enqueue(req);
            mUpdateDlId = id;
            getSharedPreferences("farsipsx_update", MODE_PRIVATE).edit().putLong("dl_id", id).apply();
            openUpdateProgressDialog();
            startUpdatePolling();
        } catch (Exception ex) {
            android.widget.Toast.makeText(this, "شروع دانلود آپدیت ناموفق بود",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }
    /** PS1App: in-app download window (percent + MB) while DownloadManager runs. */
    private void openUpdateProgressDialog() {
        closeUpdateDialog();
        android.app.ProgressDialog dlg = new android.app.ProgressDialog(this);
        dlg.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
        dlg.setTitle("دانلود آپدیت");
        dlg.setMessage("در حال دریافت…");
        dlg.setMax(100);
        dlg.setCancelable(false);
        dlg.setButton(android.app.ProgressDialog.BUTTON_NEGATIVE, "لغو",
                (d, w) -> cancelUpdateDownload());
        mUpdateDlg = dlg;
        dlg.show();
    }

    private void startUpdatePolling() {
        stopUpdatePolling();
        mUpdatePolling = true;
        handler.post(mUpdatePoller);
    }

    private void stopUpdatePolling() {
        mUpdatePolling = false;
        handler.removeCallbacks(mUpdatePoller);
    }

    private void pollUpdateProgress() {
        if (mUpdateDlId < 0)
            return;
        try {
            android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            try (android.database.Cursor c = dm.query(new android.app.DownloadManager.Query()
                    .setFilterById(mUpdateDlId))) {
                if (c == null)
                    return;
                if (c.moveToFirst()) {
                    int status = c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));
                    long sofar = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    long total = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    if (total > 0) {
                        int percent = (int) Math.min(100L, sofar * 100L / total);
                        if (mUpdateDlg != null && mUpdateDlg.isShowing()) {
                            mUpdateDlg.setProgress(percent);
                            mUpdateDlg.setMessage("در حال دریافت… " + percent + "٪ ("
                                    + (sofar / 1048576) + " از " + (total / 1048576) + " مگابایت)");
                        }
                    }
                    if (status == android.app.DownloadManager.STATUS_SUCCESSFUL) {
                        stopUpdatePolling();
                        closeUpdateDialog();
                        openUpdateApk(mUpdateDlId);
                        return;
                    }
                    if (status == android.app.DownloadManager.STATUS_FAILED) {
                        stopUpdatePolling();
                        closeUpdateDialog();
                        android.widget.Toast.makeText(this, "دانلود آپدیت ناموفق بود",
                                android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void cancelUpdateDownload() {
        stopUpdatePolling();
        try {
            android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (mUpdateDlId >= 0)
                dm.remove(mUpdateDlId);
        } catch (Throwable ignored) {
        }
        closeUpdateDialog();
    }

    private void closeUpdateDialog() {
        if (mUpdateDlg != null) {
            try { mUpdateDlg.dismiss(); } catch (Throwable ignored) { }
            mUpdateDlg = null;
        }
    }

    private void openUpdateApk(long id) {
        if (id < 0 || mInstallLaunched || pendingUpdateUrl() == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("farsipsx_update", MODE_PRIVATE);
        if (prefs.getLong("dl_id", -1) != id) return;
        prefs.edit().remove("dl_id").apply();
        try {
            // DownloadManager already wrote this file. Copying it onto itself truncates it.
            java.io.File apk = new java.io.File(getExternalFilesDir(null), "update.apk");
            android.content.pm.PackageInfo info =
                    getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (info == null || !getPackageName().equals(info.packageName)
                    || !UpdateVersion.isNewer(info.versionName, BuildConfig.VERSION_NAME)) {
                android.widget.Toast.makeText(this, "فایل دریافتی نسخهٔ جدیدتر این بازی نیست",
                        android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            mInstallLaunched = true;
            installUpdateFile(apk);
        } catch (Throwable ex) {
            mInstallLaunched = false;
        }
    }

    /** PS1App: session-based install (no ACTION_VIEW package-archive). */
    private void installUpdateFile(java.io.File apk) {
        try {
            android.content.pm.PackageInstaller pi = getPackageManager().getPackageInstaller();
            android.content.pm.PackageInstaller.SessionParams params =
                    new android.content.pm.PackageInstaller.SessionParams(
                            android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            int sessionId = pi.createSession(params);
            android.content.pm.PackageInstaller.Session session = pi.openSession(sessionId);
            try {
                java.io.InputStream in = new java.io.FileInputStream(apk);
                java.io.OutputStream out = session.openWrite("farsipsx_update", 0, apk.length());
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0)
                    out.write(buf, 0, n);
                session.fsync(out);
                out.close();
                in.close();
            } catch (Throwable ex) {
                try { session.abandon(); } catch (Throwable ignored) { }
                throw ex;
            }

            android.content.Intent confirm = new android.content.Intent(INSTALL_RESULT_ACTION);
            confirm.setPackage(getPackageName());
            android.app.PendingIntent pint = android.app.PendingIntent.getBroadcast(this, sessionId,
                    confirm,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT
                            | android.app.PendingIntent.FLAG_MUTABLE);
            session.commit(pint.getIntentSender());
            session.close();
        } catch (Throwable ex) {
            mInstallLaunched = false;
            android.widget.Toast.makeText(this, "نصب آپدیت ناموفق بود",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private static final String INSTALL_RESULT_ACTION = BuildConfig.APPLICATION_ID + ".INSTALL_RESULT";

    private final android.content.BroadcastReceiver installReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, android.content.Intent intent) {
            int status = intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS,
                    android.content.pm.PackageInstaller.STATUS_FAILURE);
            if (status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
                android.content.Intent confirm = intent.getParcelableExtra(
                        android.content.Intent.EXTRA_INTENT);
                mInstallLaunched = false;
                if (confirm != null) {
                    confirm.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(confirm);
                    } catch (Throwable ignored) {
                    }
                }
                return;
            }
            if (status == android.content.pm.PackageInstaller.STATUS_SUCCESS) {
                try {
                    new java.io.File(getExternalFilesDir(null), "update.apk").delete();
                } catch (Throwable ignored) {
                }
            } else {
                android.widget.Toast.makeText(context, "نصب آپدیت انجام نشد"
                        + " (" + status + ")", android.widget.Toast.LENGTH_LONG).show();
            }
        }
    };
    @Override
    protected void onResume() {
        super.onResume();
        // forced updates re-show on every return to the launcher until installed
        if (pendingUpdateForced()) maybeShowAppUpdate();

        // PS1App: coming back from a netplay game while the room is still
        // running -> land straight in that room (rejoin prompt included)
        try {
            NetplayOnlineClient cl = NetplayOnlineClient.peek();
            org.json.JSONObject rs = cl == null ? null : cl.currentRoomState();
            if (rs != null && rs.optBoolean("started", false)
                    && getSupportFragmentManager().findFragmentByTag("NetplayFlow") == null) {
                android.os.Bundle args = new android.os.Bundle();
                args.putString("game", BuildConfig.GAME_NAME);
                NetplayOnlineFlowDialogFragment flow = new NetplayOnlineFlowDialogFragment();
                flow.setArguments(args);
                flow.show(getSupportFragmentManager(), "NetplayFlow");
            }
        } catch (Throwable ignored) {
        }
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
    /** Shows the Persian name under the English one, or hides the row when empty. */
    private void setPersianName(TextView view, String name) {
        if (view == null)
            return;
        String text = name == null ? "" : name.trim();
        if (text.isEmpty()) {
            view.setText("");
            view.setVisibility(View.GONE);
        } else {
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        }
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
        try {
            stopUpdatePolling();
            closeUpdateDialog();
            unregisterReceiver(updateReceiver);
        } catch (Throwable ignored) {
        }
        handler.removeCallbacksAndMessages(null);
        exitCloseRunnable = null;
        for (Animator animator : ambientAnimators)
            animator.cancel();
        for (Animator animator : wordAnimators)
            animator.cancel();
        for (Animator animator : suggestionAnimators)
            animator.cancel();
        if (coverGlare != null)
            coverGlare.stopSweep();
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
