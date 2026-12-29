package com.tgklive.smbc4;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity implements InputManager.InputDeviceListener {

    private static final String PREFS = "tgk_smbc4_prefs";
    private static final String KEY_LAYOUT = "layout_mode";     // 0 = 4:3, 1 = FULL
    private static final String KEY_ROTATION = "rotation_mode"; // 0=AUTO, 1=PORTRAIT, 2=LANDSCAPE, 3=FLIPPED
    private static final String KEY_TOUCH = "touch_mode";       // 0=AUTO, 1=OFF, 2=ON
    private static final String KEY_PROFILE = "otg_profile";    // 0=USB-OTG, 1=Bluetooth

    private static final int SRC_HAT_LEFT   = 10001;
    private static final int SRC_HAT_RIGHT  = 10002;
    private static final int SRC_HAT_UP     = 10003;
    private static final int SRC_HAT_DOWN   = 10004;
    private static final int SRC_LX_LEFT    = 10011;
    private static final int SRC_LX_RIGHT   = 10012;
    private static final int SRC_LY_UP      = 10013;
    private static final int SRC_LY_DOWN    = 10014;
    private static final int SRC_RX_LEFT    = 10021;
    private static final int SRC_RX_RIGHT   = 10022;
    private static final int SRC_RY_UP      = 10023;
    private static final int SRC_RY_DOWN    = 10024;
    private static final int SRC_LTRIGGER   = 10031;
    private static final int SRC_RTRIGGER   = 10032;
    private static final int SRC_SCANCODE_OFFSET = 20000;

    private static class ActionDef {
        final String id, label, jsKey, jsCode;
        final int defaultSrc;
        ActionDef(String id, String label, String jsKey, String jsCode, int defaultSrc) {
            this.id = id; this.label = label; this.jsKey = jsKey; this.jsCode = jsCode; this.defaultSrc = defaultSrc;
        }
    }

    private static final ActionDef[] ACTIONS = new ActionDef[] {
        new ActionDef("left",    "Move Left",          "ArrowLeft",  "ArrowLeft",  KeyEvent.KEYCODE_DPAD_LEFT),
        new ActionDef("right",   "Move Right",         "ArrowRight", "ArrowRight", KeyEvent.KEYCODE_DPAD_RIGHT),
        new ActionDef("up",      "Move Up / Aim Up",   "ArrowUp",    "ArrowUp",    KeyEvent.KEYCODE_DPAD_UP),
        new ActionDef("down",    "Move Down",          "ArrowDown",  "ArrowDown",  KeyEvent.KEYCODE_DPAD_DOWN),
        new ActionDef("jump",    "Jump (A)",           "z",          "KeyZ",       KeyEvent.KEYCODE_BUTTON_A),
        new ActionDef("jump2",   "Jump Alt (B)",       "z",          "KeyZ",       KeyEvent.KEYCODE_BUTTON_B),
        new ActionDef("attack",  "Attack / Shoot (X)", "x",          "KeyX",       KeyEvent.KEYCODE_BUTTON_X),
        new ActionDef("atk2",    "Attack Alt (L1)",    "x",          "KeyX",       KeyEvent.KEYCODE_BUTTON_L1),
        new ActionDef("special", "Special Power (Y)",  "c",          "KeyC",       KeyEvent.KEYCODE_BUTTON_Y),
        new ActionDef("spec2",   "Special Alt (R1)",   "c",          "KeyC",       KeyEvent.KEYCODE_BUTTON_R1),
        new ActionDef("turbo",   "Turbo Rapid Fire",   "t",          "KeyT",       SRC_RTRIGGER),
        new ActionDef("hero",    "Swap Hero (Select)", "a",          "KeyA",       KeyEvent.KEYCODE_BUTTON_SELECT),
        new ActionDef("pause",   "Pause / Start",      "Enter",      "Enter",      KeyEvent.KEYCODE_BUTTON_START)
    };

    private SharedPreferences prefs;
    private InputManager inputManager;
    private FrameLayout rootLayout, gameBox;
    private WebView webView;
    private TextView menuPill, rotatePill;
    private FrameLayout touchOverlay;

    private final Map<String, Integer> bindings = new HashMap<>();
    private final Set<Integer> activeAnalogSrc = new HashSet<>();
    private final Set<String> heldJsCodes = new HashSet<>();
    private final Map<Integer, Boolean> rawKeyState = new HashMap<>();

    private int layoutMode = 0, rotationMode = 0, touchMode = 0, profileIdx = 0;
    private int lastPadCount = 0;

    private Dialog mapDialog;
    private String listeningActionId = null;
    private TextView listeningHintText = null, diagText = null;
    private final Map<String, TextView> mapValueViews = new HashMap<>();
    private final Map<String, LinearLayout> mapRowViews = new HashMap<>();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUI();

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        layoutMode = prefs.getInt(KEY_LAYOUT, 0);
        rotationMode = prefs.getInt(KEY_ROTATION, 0);
        touchMode = prefs.getInt(KEY_TOUCH, 0);
        profileIdx = prefs.getInt(KEY_PROFILE, 0);
        loadBindings();

        inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (inputManager != null) inputManager.registerInputDeviceListener(this, null);

        buildUI();

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setAllowFileAccess(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                applyTouchVisibility();
            }
        });
        webView.loadUrl("file:///android_asset/index.html");

        applyRotationMode();
        applyLayoutMode();
        lastPadCount = countConnectedGamepads();
        updateOtgUI();
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        );
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundBox(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) d.setStroke(dp(strokeDp), stroke);
        return d;
    }

    private void buildUI() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.BLACK);

        gameBox = new FrameLayout(this);
        gameBox.setBackgroundColor(Color.BLACK);
        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        gameBox.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootLayout.addView(gameBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        menuPill = new TextView(this);
        menuPill.setText("⚙");
        menuPill.setTextColor(Color.WHITE);
        menuPill.setTextSize(14);
        menuPill.setPadding(dp(10), dp(4), dp(10), dp(5));
        menuPill.setFocusable(false);
        menuPill.setOnClickListener(v -> showMenuDialog());
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        pLp.setMargins(0, dp(8), dp(8), 0);
        rootLayout.addView(menuPill, pLp);

        rotatePill = new TextView(this);
        rotatePill.setText("↻");
        rotatePill.setTextColor(Color.WHITE);
        rotatePill.setTextSize(14);
        rotatePill.setTypeface(null, Typeface.BOLD);
        rotatePill.setPadding(dp(10), dp(4), dp(10), dp(5));
        rotatePill.setBackground(roundBox(Color.parseColor("#880D1226"), Color.parseColor("#88FFE047"), 1, 18));
        rotatePill.setFocusable(false);
        rotatePill.setOnClickListener(v -> {
            rotationMode = (rotationMode + 1) % 4;
            applyRotationMode();
            Toast.makeText(this, rotationLabel(rotationMode), Toast.LENGTH_SHORT).show();
        });
        FrameLayout.LayoutParams rLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        rLp.setMargins(0, dp(8), dp(54), 0);
        rootLayout.addView(rotatePill, rLp);

        touchOverlay = buildNativeTouchPad();
        rootLayout.addView(touchOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        menuPill.bringToFront();
        rotatePill.bringToFront();
        setContentView(rootLayout);
    }

    private View makeTouchBtn(String label, int bgHex, int strokeHex, String jsKey, String jsCode, int radiusDp) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.parseColor("#E6FFFFFF"));
        tv.setTextSize(11);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(roundBox(bgHex, strokeHex, 2, radiusDp));
        tv.setFocusable(false);
        tv.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
                v.setAlpha(0.6f);
                if ("Enter".equals(jsCode) || "KeyA".equals(jsCode)) {
                    webView.evaluateJavascript("if(window.__tgkKey)window.__tgkKey('keydown','" + jsKey + "','" + jsCode + "');", null);
                } else {
                    sendJs(jsKey, jsCode, true);
                }
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL || act == MotionEvent.ACTION_POINTER_UP) {
                v.setAlpha(1f);
                if (!"Enter".equals(jsCode) && !"KeyA".equals(jsCode)) sendJs(jsKey, jsCode, false);
            }
            return true;
        });
        return tv;
    }

    // Touch controls live cleanly on the black sidebars (landscape) or below 4:3 (portrait) — ZERO overlap on gameplay!
    private FrameLayout buildNativeTouchPad() {
        FrameLayout pad = new FrameLayout(this);
        pad.setFocusable(false);

        int bg = Color.parseColor("#44FFFFFF");
        int st = Color.parseColor("#99FFFFFF");

        // LEFT: SELECT + D-PAD
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        View sel = makeTouchBtn("SELECT", Color.parseColor("#33FFFFFF"), st, "a", "KeyA", 16);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(74), dp(28));
        sLp.setMargins(0, 0, 0, dp(10));
        left.addView(sel, sLp);

        LinearLayout dRow1 = new LinearLayout(this); dRow1.setGravity(Gravity.CENTER);
        dRow1.addView(makeTouchBtn("▲", bg, st, "ArrowUp", "ArrowUp", 8), new LinearLayout.LayoutParams(dp(46), dp(46)));
        left.addView(dRow1);

        LinearLayout dRow2 = new LinearLayout(this); dRow2.setGravity(Gravity.CENTER);
        View lB = makeTouchBtn("◀", bg, st, "ArrowLeft", "ArrowLeft", 8);
        View mid = new View(this);
        View rB = makeTouchBtn("▶", bg, st, "ArrowRight", "ArrowRight", 8);
        dRow2.addView(lB, new LinearLayout.LayoutParams(dp(46), dp(46)));
        dRow2.addView(mid, new LinearLayout.LayoutParams(dp(36), dp(46)));
        dRow2.addView(rB, new LinearLayout.LayoutParams(dp(46), dp(46)));
        left.addView(dRow2);

        LinearLayout dRow3 = new LinearLayout(this); dRow3.setGravity(Gravity.CENTER);
        dRow3.addView(makeTouchBtn("▼", bg, st, "ArrowDown", "ArrowDown", 8), new LinearLayout.LayoutParams(dp(46), dp(46)));
        left.addView(dRow3);

        FrameLayout.LayoutParams lLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lLp.setMargins(dp(14), 0, 0, dp(22));
        pad.addView(left, lLp);

        // RIGHT: START + X (Special) / Y (Attack) / B (Jump) diamond — exact Screenshot 4 feel!
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        View sta = makeTouchBtn("START", Color.parseColor("#33FFFFFF"), st, "Enter", "Enter", 16);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(dp(74), dp(28));
        stLp.setMargins(0, 0, 0, dp(10));
        right.addView(sta, stLp);

        LinearLayout abTop = new LinearLayout(this); abTop.setGravity(Gravity.CENTER);
        abTop.addView(makeTouchBtn("X\nSP", bg, Color.parseColor("#BBFFE047"), "c", "KeyC", 30), new LinearLayout.LayoutParams(dp(56), dp(56)));
        right.addView(abTop);

        LinearLayout abBot = new LinearLayout(this); abBot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams yLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        yLp.setMargins(0, -dp(4), dp(10), 0);
        abBot.addView(makeTouchBtn("Y\nATK", bg, Color.parseColor("#BBFF4260"), "x", "KeyX", 30), yLp);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        bLp.setMargins(0, dp(18), 0, 0);
        abBot.addView(makeTouchBtn("B\nJMP", bg, Color.parseColor("#BB00D9FF"), "z", "KeyZ", 30), bLp);
        right.addView(abBot);

        FrameLayout.LayoutParams rLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        rLp.setMargins(0, 0, dp(14), dp(16));
        pad.addView(right, rLp);

        return pad;
    }

    private String rotationLabel(int m) {
        switch (m) {
            case 1: return "Portrait";
            case 2: return "Landscape";
            case 3: return "Landscape (Flipped)";
            default: return "Auto Rotate";
        }
    }

    private void applyRotationMode() {
        switch (rotationMode) {
            case 1: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT); break;
            case 2: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE); break;
            case 3: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE); break;
            default: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR); break;
        }
        prefs.edit().putInt(KEY_ROTATION, rotationMode).apply();
    }

    private void applyLayoutMode() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int sw = dm.widthPixels, sh = dm.heightPixels;
        if (layoutMode == 0) {
            int bw = sw, bh = Math.round(sw * 3f / 4f);
            if (bh > sh) { bh = sh; bw = Math.round(sh * 4f / 3f); }
            gameBox.setLayoutParams(new FrameLayout.LayoutParams(bw, bh, Gravity.CENTER));
        } else {
            gameBox.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        }
        prefs.edit().putInt(KEY_LAYOUT, layoutMode).apply();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (rootLayout != null) rootLayout.post(this::applyLayoutMode);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    // ===== InputDeviceListener for OTG disconnect auto-pause! =====
    @Override
    public void onInputDeviceAdded(int deviceId) {
        updateOtgUI();
        applyTouchVisibility();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        int now = countConnectedGamepads();
        if (lastPadCount > 0 && now == 0) {
            Toast.makeText(this, "OTG Controller disconnected — Game Paused!", Toast.LENGTH_SHORT).show();
            webView.evaluateJavascript("if(window.__tgkPauseForOtg)window.__tgkPauseForOtg();", null);
        }
        lastPadCount = now;
        updateOtgUI();
        applyTouchVisibility();
    }

    @Override
    public void onInputDeviceChanged(int deviceId) { updateOtgUI(); }

    private int countConnectedGamepads() {
        int c = 0;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null) continue;
            int s = d.getSources();
            if (((s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD)
                || ((s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)) c++;
        }
        return c;
    }

    private void updateOtgUI() {
        int cnt = countConnectedGamepads();
        lastPadCount = cnt;
        if (cnt > 0) {
            menuPill.setText("⚙ ●");
            menuPill.setTextColor(Color.parseColor("#4CFF8C"));
            menuPill.setBackground(roundBox(Color.parseColor("#990A261B"), Color.parseColor("#4CFF8C"), 1, 18));
        } else {
            menuPill.setText("⚙");
            menuPill.setTextColor(Color.WHITE);
            menuPill.setBackground(roundBox(Color.parseColor("#880D1226"), Color.parseColor("#8800D9FF"), 1, 18));
        }
    }

    private void applyTouchVisibility() {
        boolean hide = (touchMode == 1) || (touchMode == 0 && countConnectedGamepads() > 0);
        if (touchOverlay != null) touchOverlay.setVisibility(hide ? View.GONE : View.VISIBLE);
    }

    private String profilePrefix() { return profileIdx == 0 ? "p0_" : "p1_"; }
    private String profileName()   { return profileIdx == 0 ? "USB-OTG" : "Bluetooth"; }

    private void loadBindings() {
        bindings.clear();
        String p = profilePrefix();
        for (ActionDef a : ACTIONS) {
            bindings.put(a.id, prefs.getInt(p + a.id, a.defaultSrc));
        }
    }

    private void saveBinding(String actionId, int srcCode) {
        bindings.put(actionId, srcCode);
        prefs.edit().putInt(profilePrefix() + actionId, srcCode).apply();
        TextView tv = mapValueViews.get(actionId);
        if (tv != null) tv.setText(describeSrc(srcCode));
        LinearLayout rw = mapRowViews.get(actionId);
        if (rw != null) rw.setBackground(roundBox(Color.parseColor("#13162D"), Color.parseColor("#2A335C"), 1, 8));
        listeningActionId = null;
        if (listeningHintText != null) {
            listeningHintText.setText("Saved ✓ (" + describeSrc(srcCode) + ") to " + profileName());
            listeningHintText.setTextColor(Color.parseColor("#4CFF8C"));
        }
    }

    private boolean isExternalGameInput(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN
            || kc == KeyEvent.KEYCODE_POWER || kc == KeyEvent.KEYCODE_HOME) return false;
        int src = event.getSource();
        return (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            || (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            || (src & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
            || KeyEvent.isGamepadButton(kc) || event.getDeviceId() > 0;
    }

    private int resolveKeySrc(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc != KeyEvent.KEYCODE_UNKNOWN && kc != 0) return kc;
        int sc = event.getScanCode();
        return sc > 0 ? (SRC_SCANCODE_OFFSET + sc) : 0;
    }

    private String describeSrc(int src) {
        if (src == 0) return "None";
        if (src >= SRC_SCANCODE_OFFSET) return "SCAN #" + (src - SRC_SCANCODE_OFFSET);
        switch (src) {
            case SRC_HAT_LEFT:  return "D-Pad Left";
            case SRC_HAT_RIGHT: return "D-Pad Right";
            case SRC_HAT_UP:    return "D-Pad Up";
            case SRC_HAT_DOWN:  return "D-Pad Down";
            case SRC_LX_LEFT:   return "L-Stick Left";
            case SRC_LX_RIGHT:  return "L-Stick Right";
            case SRC_LY_UP:     return "L-Stick Up";
            case SRC_LY_DOWN:   return "L-Stick Down";
            case SRC_RX_LEFT:   return "R-Stick Left";
            case SRC_RX_RIGHT:  return "R-Stick Right";
            case SRC_RY_UP:     return "R-Stick Up";
            case SRC_RY_DOWN:   return "R-Stick Down";
            case SRC_LTRIGGER:  return "L2 Trigger";
            case SRC_RTRIGGER:  return "R2 Trigger";
            default: return KeyEvent.keyCodeToString(src).replace("KEYCODE_", "");
        }
    }

    private void sendJs(String jsKey, String jsCode, boolean down) {
        if (down && heldJsCodes.contains(jsCode)) return;
        if (!down && !heldJsCodes.contains(jsCode)) return;
        if (down) heldJsCodes.add(jsCode); else heldJsCodes.remove(jsCode);
        String t = down ? "keydown" : "keyup";
        webView.evaluateJavascript("if(window.__tgkKey)window.__tgkKey('" + t + "','" + jsKey + "','" + jsCode + "');", null);
        if ("KeyA".equals(jsCode) && down) {
            webView.evaluateJavascript("if(window.__tgkCycleHero)window.__tgkCycleHero();", null);
        }
    }

    private boolean handleSource(int srcCode, boolean down) {
        if (listeningActionId != null) {
            if (down && srcCode != 0) saveBinding(listeningActionId, srcCode);
            return true;
        }
        boolean matched = false;
        for (ActionDef a : ACTIONS) {
            Integer m = bindings.get(a.id);
            if (m != null && m == srcCode) {
                sendJs(a.jsKey, a.jsCode, down);
                matched = true;
            }
        }
        return matched;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        if (isExternalGameInput(event)) {
            int srcCode = resolveKeySrc(event);
            boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
            boolean up = event.getAction() == KeyEvent.ACTION_UP;
            if (down || up) {
                updateOtgUI();
                Boolean prev = rawKeyState.get(srcCode);
                if (prev == null || prev != down) {
                    rawKeyState.put(srcCode, down);
                    if (down && diagText != null) diagText.setText("Last: " + describeSrc(srcCode) + " (kc=" + kc + ", sc=" + event.getScanCode() + ")");
                    if (handleSource(srcCode, down)) return true;
                } else return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int src = event.getSource();
        if ((src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            || (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) {
            updateOtgUI();
            float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
            float lx   = event.getAxisValue(MotionEvent.AXIS_X);
            float ly   = event.getAxisValue(MotionEvent.AXIS_Y);
            float rx   = event.getAxisValue(MotionEvent.AXIS_Z);
            float ry   = event.getAxisValue(MotionEvent.AXIS_RZ);
            float lt   = Math.max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE));
            float rt   = Math.max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS));

            checkAxis(SRC_HAT_LEFT,  hatX < -0.5f, "ArrowLeft",  "ArrowLeft",  true);
            checkAxis(SRC_HAT_RIGHT, hatX >  0.5f, "ArrowRight", "ArrowRight", true);
            checkAxis(SRC_HAT_UP,    hatY < -0.5f, "ArrowUp",    "ArrowUp",    true);
            checkAxis(SRC_HAT_DOWN,  hatY >  0.5f, "ArrowDown",  "ArrowDown",  true);
            checkAxis(SRC_LX_LEFT,   lx < -0.45f,  "ArrowLeft",  "ArrowLeft",  true);
            checkAxis(SRC_LX_RIGHT,  lx >  0.45f,  "ArrowRight", "ArrowRight", true);
            checkAxis(SRC_LY_UP,     ly < -0.45f,  "ArrowUp",    "ArrowUp",    true);
            checkAxis(SRC_LY_DOWN,   ly >  0.45f,  "ArrowDown",  "ArrowDown",  true);
            checkAxis(SRC_RX_LEFT,   rx < -0.55f,  null, null, false);
            checkAxis(SRC_RX_RIGHT,  rx >  0.55f,  null, null, false);
            checkAxis(SRC_RY_UP,     ry < -0.55f,  null, null, false);
            checkAxis(SRC_RY_DOWN,   ry >  0.55f,  null, null, false);
            checkAxis(SRC_LTRIGGER,  lt >  0.5f,   null, null, false);
            checkAxis(SRC_RTRIGGER,  rt >  0.5f,   null, null, false);
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    private void checkAxis(int srcCode, boolean now, String fbKey, String fbCode, boolean fb) {
        boolean was = activeAnalogSrc.contains(srcCode);
        if (now == was) return;
        if (now) activeAnalogSrc.add(srcCode); else activeAnalogSrc.remove(srcCode);
        if (now && diagText != null) diagText.setText("Last: " + describeSrc(srcCode) + " (axis)");
        if (listeningActionId != null) {
            if (now) saveBinding(listeningActionId, srcCode);
            return;
        }
        if (!handleSource(srcCode, now) && fb && fbKey != null) sendJs(fbKey, fbCode, now);
    }

    // ===== MENU =====
    private void showMenuDialog() {
        String otg = countConnectedGamepads() > 0 ? "Connected ✓" : "Waiting";
        String[] items = new String[] {
            "🎮  OTG Key Map [" + profileName() + "] (" + otg + ")",
            "🔄  Switch Profile: " + (profileIdx == 0 ? "USB-OTG → Bluetooth" : "Bluetooth → USB-OTG"),
            "🦸  Swap Hero (Mid-Game)",
            "🎨  Switch Theme (8-BIT / CASTLE / GB / CYBER)",
            "📊  Toggle Chat Vote Banner",
            "⏸  BRB Screen (Be Right Back)",
            "🚀  Starting Soon Screen",
            "👆  Touch Pad: " + (touchMode == 1 ? "OFF" : (touchMode == 2 ? "ON" : "AUTO")),
            "📐  Screen: " + (layoutMode == 0 ? "4:3 → FULL" : "FULL → 4:3"),
            "↻  Rotation: " + rotationLabel(rotationMode),
            "🔊  Toggle Mute Sound",
            "👁  Hide Corner Pills (Back key shows)"
        };

        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("TGK SMBC 4")
            .setItems(items, (d, w) -> {
                switch (w) {
                    case 0: showMappingDialog(); break;
                    case 1:
                        profileIdx = profileIdx == 0 ? 1 : 0;
                        prefs.edit().putInt(KEY_PROFILE, profileIdx).apply();
                        loadBindings();
                        Toast.makeText(this, "Profile: " + profileName(), Toast.LENGTH_SHORT).show();
                        break;
                    case 2: webView.evaluateJavascript("if(window.__tgkCycleHero)window.__tgkCycleHero();", null); break;
                    case 3: webView.evaluateJavascript("if(window.__tgkCycleTheme)window.__tgkCycleTheme();", null); break;
                    case 4: webView.evaluateJavascript("if(window.__tgkToggleVote)window.__tgkToggleVote();", null); break;
                    case 5: webView.evaluateJavascript("if(window.__tgkToggleBrb)window.__tgkToggleBrb('BE RIGHT BACK');", null); break;
                    case 6: webView.evaluateJavascript("if(window.__tgkToggleBrb)window.__tgkToggleBrb('STARTING SOON');", null); break;
                    case 7:
                        touchMode = (touchMode + 1) % 3;
                        prefs.edit().putInt(KEY_TOUCH, touchMode).apply();
                        applyTouchVisibility();
                        break;
                    case 8: layoutMode = layoutMode == 0 ? 1 : 0; applyLayoutMode(); break;
                    case 9:
                        rotationMode = (rotationMode + 1) % 4;
                        applyRotationMode();
                        Toast.makeText(this, rotationLabel(rotationMode), Toast.LENGTH_SHORT).show();
                        break;
                    case 10: webView.evaluateJavascript("if(window.__tgkToggleMute)window.__tgkToggleMute();", null); break;
                    case 11:
                        menuPill.setVisibility(View.GONE);
                        rotatePill.setVisibility(View.GONE);
                        Toast.makeText(this, "Hidden! Press Back key to reopen.", Toast.LENGTH_SHORT).show();
                        break;
                }
            })
            .setNegativeButton("Close", null)
            .show();
    }

    private class MapperDialog extends Dialog {
        MapperDialog(Context ctx) { super(ctx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar); }
        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            int kc = event.getKeyCode();
            if (listeningActionId != null) {
                if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(event);
                int srcCode = resolveKeySrc(event);
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && srcCode != 0) {
                    if (diagText != null) diagText.setText("Last: " + describeSrc(srcCode) + " (kc=" + kc + ", sc=" + event.getScanCode() + ")");
                    saveBinding(listeningActionId, srcCode);
                }
                return true;
            }
            if (isExternalGameInput(event) && kc != KeyEvent.KEYCODE_BACK) return true;
            return super.dispatchKeyEvent(event);
        }
        @Override
        public boolean dispatchGenericMotionEvent(MotionEvent event) {
            return MainActivity.this.dispatchGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event);
        }
    }

    private void showMappingDialog() {
        mapValueViews.clear();
        mapRowViews.clear();
        listeningActionId = null;

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackground(roundBox(Color.parseColor("#0A0D1E"), Color.parseColor("#00D9FF"), 2, 12));
        outer.setPadding(dp(14), dp(14), dp(14), dp(12));

        TextView title = new TextView(this);
        title.setText("TGK SMBC 4 • " + profileName() + " Map");
        title.setTextColor(Color.WHITE);
        title.setTextSize(15);
        title.setTypeface(null, Typeface.BOLD);
        outer.addView(title);

        listeningHintText = new TextView(this);
        listeningHintText.setText("Tap any row, then press ANY button, D-Pad, Stick or L2/R2!");
        listeningHintText.setTextColor(Color.parseColor("#00D9FF"));
        listeningHintText.setTextSize(11);
        listeningHintText.setPadding(0, dp(3), 0, dp(4));
        outer.addView(listeningHintText);

        diagText = new TextView(this);
        diagText.setText("Last: (press any controller button)");
        diagText.setTextColor(Color.parseColor("#FFE047"));
        diagText.setTextSize(10.5f);
        diagText.setPadding(dp(8), dp(5), dp(8), dp(5));
        diagText.setBackground(roundBox(Color.parseColor("#161326"), Color.parseColor("#3B335C"), 1, 6));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.setMargins(0, 0, 0, dp(8));
        outer.addView(diagText, dLp);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        for (ActionDef a : ACTIONS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            row.setBackground(roundBox(Color.parseColor("#13162D"), Color.parseColor("#2A335C"), 1, 8));
            row.setFocusable(false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, 0, 0, dp(5));

            TextView lbl = new TextView(this);
            lbl.setText(a.label);
            lbl.setTextColor(Color.WHITE);
            lbl.setTextSize(12.5f);
            lbl.setTypeface(null, Typeface.BOLD);
            row.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView val = new TextView(this);
            val.setText(describeSrc(bindings.get(a.id)));
            val.setTextColor(Color.parseColor("#FFE047"));
            val.setTextSize(11);
            val.setTypeface(null, Typeface.BOLD);
            mapValueViews.put(a.id, val);
            mapRowViews.put(a.id, row);
            row.addView(val);

            row.setOnClickListener(v -> {
                for (LinearLayout o : mapRowViews.values()) o.setBackground(roundBox(Color.parseColor("#13162D"), Color.parseColor("#2A335C"), 1, 8));
                row.setBackground(roundBox(Color.parseColor("#2D0F38"), Color.parseColor("#F000FF"), 2, 8));
                listeningActionId = a.id;
                listeningHintText.setText("WAITING → " + a.label);
                listeningHintText.setTextColor(Color.parseColor("#FF5AE0"));
            });
            list.addView(row, rlp);
        }
        sv.addView(list);
        outer.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(310)));

        LinearLayout br = new LinearLayout(this);
        br.setOrientation(LinearLayout.HORIZONTAL);
        br.setPadding(0, dp(8), 0, 0);
        Button resetBtn = new Button(this);
        resetBtn.setText("Reset Profile");
        resetBtn.setFocusable(false);
        resetBtn.setOnClickListener(v -> {
            SharedPreferences.Editor ed = prefs.edit();
            for (ActionDef a : ACTIONS) ed.remove(profilePrefix() + a.id);
            ed.apply();
            loadBindings();
            for (ActionDef a : ACTIONS) {
                TextView tv = mapValueViews.get(a.id);
                if (tv != null) tv.setText(describeSrc(bindings.get(a.id)));
            }
            listeningActionId = null;
            listeningHintText.setText("Profile reset!");
        });
        br.addView(resetBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button doneBtn = new Button(this);
        doneBtn.setText("Done");
        doneBtn.setFocusable(false);
        doneBtn.setOnClickListener(v -> { listeningActionId = null; if (mapDialog != null) mapDialog.dismiss(); });
        br.addView(doneBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outer.addView(br);

        mapDialog = new MapperDialog(this);
        mapDialog.setContentView(outer);
        mapDialog.setOnDismissListener(d -> { listeningActionId = null; webView.requestFocus(); });
        Window w = mapDialog.getWindow();
        if (w != null) {
            w.setLayout(Math.min(dp(420), (int)(getResources().getDisplayMetrics().widthPixels * 0.94f)), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
        mapDialog.show();
    }

    @Override
    public void onBackPressed() {
        menuPill.setVisibility(View.VISIBLE);
        rotatePill.setVisibility(View.VISIBLE);
        showMenuDialog();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
        updateOtgUI();
        applyTouchVisibility();
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (inputManager != null) inputManager.unregisterInputDeviceListener(this);
        super.onDestroy();
    }
}
