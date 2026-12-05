package io.github.virresh.matvt.engine.impl;

import static io.github.virresh.matvt.helper.Helper.helperContext;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.CountDownTimer;
import android.os.Handler;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.virresh.matvt.helper.Helper;
import io.github.virresh.matvt.view.MouseCursorView;
import io.github.virresh.matvt.view.OverlayView;

public class MouseEmulationEngine {

    private static boolean DPAD_SELECT_PRESSED = false;
    private static String LOG_TAG = "MOUSE_EMULATION";

    CountDownTimer waitToChange;

    CountDownTimer disappearTimer;

    private boolean isInScrollMode = false;

    // service which started this engine
    private AccessibilityService mService;

    private final PointerControl mPointerControl;

    public static int stuckAtSide = 0;

    private int momentumStack;

    private boolean isEnabled;

    public static int bossKey;

    public static int scrollSpeed;

    public static boolean isBossKeyDisabled;

    public static boolean isBossKeySetToToggle;

    private Handler timerHandler;

    private Point DPAD_Center_Init_Point = new Point();

    private Runnable previousRunnable;

    // tells which keycodes correspond to which pointer movement in scroll and movement mode
    // scroll directions don't match keycode instruction because that's how swiping works
    private static final Map<Integer, Integer> scrollCodeMap;
    static {
        Map<Integer, Integer> integerMap = new HashMap<>();
        integerMap.put(KeyEvent.KEYCODE_DPAD_UP, PointerControl.DOWN);
        integerMap.put(KeyEvent.KEYCODE_DPAD_DOWN, PointerControl.UP);
        integerMap.put(KeyEvent.KEYCODE_DPAD_LEFT, PointerControl.RIGHT);
        integerMap.put(KeyEvent.KEYCODE_DPAD_RIGHT, PointerControl.LEFT);
        integerMap.put(KeyEvent.KEYCODE_PROG_GREEN, PointerControl.DOWN);
        integerMap.put(KeyEvent.KEYCODE_PROG_RED, PointerControl.UP);
        integerMap.put(KeyEvent.KEYCODE_PROG_BLUE, PointerControl.RIGHT);
        integerMap.put(KeyEvent.KEYCODE_PROG_YELLOW, PointerControl.LEFT);
        scrollCodeMap = Collections.unmodifiableMap(integerMap);
    }

    private static final Map<Integer, Integer> movementCodeMap;
    static {
        Map<Integer, Integer> integerMap = new HashMap<>();
        integerMap.put(KeyEvent.KEYCODE_DPAD_UP, PointerControl.UP);
        integerMap.put(KeyEvent.KEYCODE_DPAD_DOWN, PointerControl.DOWN);
        integerMap.put(KeyEvent.KEYCODE_DPAD_LEFT, PointerControl.LEFT);
        integerMap.put(KeyEvent.KEYCODE_DPAD_RIGHT, PointerControl.RIGHT);
        movementCodeMap = Collections.unmodifiableMap(integerMap);
    }

    private static final Set<Integer> actionableKeyMap;
    static {
        Set<Integer> integerSet = new HashSet<>();
        integerSet.add(KeyEvent.KEYCODE_DPAD_UP);
        integerSet.add(KeyEvent.KEYCODE_DPAD_DOWN);
        integerSet.add(KeyEvent.KEYCODE_DPAD_LEFT);
        integerSet.add(KeyEvent.KEYCODE_DPAD_RIGHT);
        integerSet.add(KeyEvent.KEYCODE_PROG_GREEN);
        integerSet.add(KeyEvent.KEYCODE_PROG_YELLOW);
        integerSet.add(KeyEvent.KEYCODE_PROG_BLUE);
        integerSet.add(KeyEvent.KEYCODE_PROG_RED);
        actionableKeyMap = Collections.unmodifiableSet(integerSet);
    }

    private static final Set<Integer> colorSet;
    static {
        Set<Integer> integerSet = new HashSet<>();
        integerSet.add(KeyEvent.KEYCODE_PROG_GREEN);
        integerSet.add(KeyEvent.KEYCODE_PROG_YELLOW);
        integerSet.add(KeyEvent.KEYCODE_PROG_BLUE);
        integerSet.add(KeyEvent.KEYCODE_PROG_RED);
        colorSet = Collections.unmodifiableSet(integerSet);
    }

    public MouseEmulationEngine (Context c, OverlayView ov) {
        momentumStack = 0;
        // overlay view for drawing mouse
        MouseCursorView mCursorView = new MouseCursorView(c);
        ov.addFullScreenLayer(mCursorView);
        mPointerControl = new PointerControl(ov, mCursorView);
        mPointerControl.disappear();
        Log.i(LOG_TAG, "X, Y: " + mPointerControl.getPointerLocation().x + ", " + mPointerControl.getPointerLocation().y);
    }

    public void init(@NonNull AccessibilityService s) {
        this.mService = s;
        mPointerControl.reset();
        timerHandler = new Handler();
        isEnabled = false;
    }

    // MOD: 遥控器没有按键重复（logcat 的 Repetition value 永远是 0），所以每次按键
    // 只会拿到一次 ACTION_DOWN。原本位移量从 momentum=0 开始累加，等于「第一次按键几乎不动」。
    // 给一个基础步进，单按一下就有明确位移。
    private static final int MOVE_BASE = 14;

    private void attachTimer (final int direction) {
        if (previousRunnable != null) {
            detachPreviousTimer();
        }
        previousRunnable = new Runnable() {
            @Override
            public void run() {
                mPointerControl.reappear();
                mPointerControl.move(direction, MOVE_BASE + momentumStack);
                momentumStack += 1;
                timerHandler.postDelayed(this, 30);
            }
        };
        timerHandler.postDelayed(previousRunnable, 0);
    }

    // MOD: 卷动手势参数。原本 createSwipe 只位移 20+px、duration 8ms，
    // 这种「超短超快」的滑动在 WebView / RecyclerView 里不会被判定成滑动，等于按了没反应。
    private static final int SCROLL_DISTANCE = 260;
    private static final int SCROLL_DURATION = 170;
    private static final int SCROLL_INTERVAL = 200;

    /**
     * Send input via Android's gestureAPI
     * Only sends swipes
     * see {@link MouseEmulationEngine#createClick(PointF, long)} for clicking at a point
     * @param originPoint
     * @param direction
     */
    private void attachGesture (final PointF originPoint, final int direction) {
        if (previousRunnable != null) {
            detachPreviousTimer();
        }
        previousRunnable = new Runnable() {
            @Override
            public void run() {
                mPointerControl.reappear();
                // MOD: 记录 dispatchGesture 的回传值，排查「有送手势但画面没动」
                boolean ok = mService.dispatchGesture(createScrollSwipe(mPointerControl.getPointerLocation(), direction), null, null);
                PointF pl = mPointerControl.getPointerLocation();
                Log.i(LOG_TAG, "scroll dispatch dir=" + direction + " from(" + (int) pl.x + "," + (int) pl.y + ") ok=" + ok);
                timerHandler.postDelayed(this, SCROLL_INTERVAL);
            }
        };
        timerHandler.postDelayed(previousRunnable, 0);
    }

    private GestureDescription createScrollSwipe (PointF originPoint, int direction) {
        // 在边界卷动时游标就贴在萤幕最外一列像素上，手势起点若真的落在那一列，
        // 系统会当成摸到萤幕边缘／系统列，整个 swipe 被丢掉（实测 WebView 完全不动）。
        // 所以依卷动方向重选起点：滑动方向的上游留足空间，保证手势有完整长度。
        final int INSET = 80;
        final int MARGIN = 240;
        int w = 1920, h = 1080;
        try {
            android.util.DisplayMetrics dm = mService.getResources().getDisplayMetrics();
            w = dm.widthPixels;
            h = dm.heightPixels;
        } catch (Exception ignored) { }
        float sx = Math.max(INSET, Math.min(originPoint.x, w - INSET));
        float sy = Math.max(INSET, Math.min(originPoint.y, h - INSET));
        // 另一个轴跟著游标走，这样卷的是游标所在那一栏的清单
        if (PointerControl.dirY[direction] < 0) sy = h - MARGIN;   // 往上滑＝内容往下卷
        else if (PointerControl.dirY[direction] > 0) sy = MARGIN;
        else if (PointerControl.dirX[direction] < 0) sx = w - MARGIN;
        else if (PointerControl.dirX[direction] > 0) sx = MARGIN;
        float endX = sx + SCROLL_DISTANCE * PointerControl.dirX[direction];
        float endY = sy + SCROLL_DISTANCE * PointerControl.dirY[direction];
        endX = Math.max(2, Math.min(endX, w - 2));
        endY = Math.max(2, Math.min(endY, h - 2));
        Path path = new Path();
        path.moveTo(sx, sy);
        path.lineTo(endX, endY);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, SCROLL_DURATION);
        return new GestureDescription.Builder().addStroke(stroke).build();
    }

    private void createSwipeForSingle (final PointF originPoint, final int direction) {
        if (previousRunnable != null) {
            detachPreviousTimer();
        }
        previousRunnable = new Runnable() {
            @Override
            public void run() {
                mPointerControl.reappear();
                mService.dispatchGesture(createSwipe(originPoint, direction, 20 + momentumStack), null, null);
                momentumStack += 1;
                timerHandler.postDelayed(this, 30);
            }
        };
        timerHandler.postDelayed(previousRunnable, 0);
    }


    /**
     * Auto Disappear mouse after some duration and reset momentum
     */
    private void detachPreviousTimer () {
        if (disappearTimer != null) {
            disappearTimer.cancel();
        }
        if (previousRunnable != null) {
            timerHandler.removeCallbacks(previousRunnable);
            momentumStack = 0;
            disappearTimer = new CountDownTimer(10000, 10000) {
                @Override
                public void onTick(long l) { }

                @Override
                public void onFinish() {
                    mPointerControl.disappear();
                }
            };
            disappearTimer.start();
        }
    }

    private static GestureDescription createClick (PointF clickPoint, long duration) {
        final int DURATION = 1 + (int) duration;
        Log.i(LOG_TAG, "Actual Duration used -- " + DURATION);
        Path clickPath = new Path();
        clickPath.moveTo(clickPoint.x, clickPoint.y);
        GestureDescription.StrokeDescription clickStroke =
                new GestureDescription.StrokeDescription(clickPath, 0, DURATION);
        GestureDescription.Builder clickBuilder = new GestureDescription.Builder();
        clickBuilder.addStroke(clickStroke);
        return clickBuilder.build();
    }

    private static GestureDescription createSwipe (PointF originPoint, int direction, int momentum) {
        final int DURATION = scrollSpeed + 8;
        Path clickPath = new Path();
        PointF lineDirection = new PointF(originPoint.x + momentum * PointerControl.dirX[direction], originPoint.y + momentum * PointerControl.dirY[direction]);
        clickPath.moveTo(originPoint.x, originPoint.y);
        clickPath.lineTo(lineDirection.x, lineDirection.y);
        GestureDescription.StrokeDescription clickStroke =
                new GestureDescription.StrokeDescription(clickPath, 0, DURATION);
        GestureDescription.Builder clickBuilder = new GestureDescription.Builder();
        clickBuilder.addStroke(clickStroke);
        return clickBuilder.build();
    }

    public boolean perform (KeyEvent keyEvent) {

        // toggle mouse mode if going via bossKey
        if (keyEvent.getKeyCode() == bossKey && !isBossKeyDisabled && !isBossKeySetToToggle) {
            if (keyEvent.getAction() == KeyEvent.ACTION_UP) {
                if (waitToChange != null) {
                    // cancel change countdown
                    waitToChange.cancel();
                    if (isEnabled) return true;
                }
            }
            if (keyEvent.getAction() == KeyEvent.ACTION_DOWN) {
                waitToChange();
                if (isEnabled){
                    isInScrollMode = !isInScrollMode;
                    Toast.makeText(mService, isInScrollMode ? "Scroll Mode: Enabled" : "Scroll Mode: Disabled",
                            Toast.LENGTH_SHORT).show();
                    return true;
                }
            }
        }
        else if (keyEvent.getKeyCode() == bossKey && !isBossKeyDisabled && isBossKeySetToToggle) {
            // MOD: 三态改二态。卷动已由 Mouse Mode 内的自动判断处理，
            // 不再单独切出 Scroll Mode，M 键就是 D-Pad ⇄ Mouse 两态
            if (keyEvent.getAction() == KeyEvent.ACTION_DOWN) {
                if (isEnabled) {
                    // Mouse / Scroll -> Dpad mode
                    setMouseModeEnabled(false);
                    isInScrollMode = false;
                } else {
                    // Dpad mode -> Mouse mode
                    setMouseModeEnabled(true);
                }
            }
            // bossKey is enabled. Handle this here itself and don't let it reach system
            return true;
        }
        else if (keyEvent.getKeyCode() == bossKey && isBossKeyDisabled) {
            // bossKey is set to disabled, let system do it's thing
            return false;
        }
        // keep full functionality on full size remotes
        if (keyEvent.getAction() == KeyEvent.ACTION_DOWN && keyEvent.getKeyCode() == KeyEvent.KEYCODE_INFO) {
            if (this.isEnabled) {
                // mouse already enabled, disable it and make it go away
                this.isEnabled = false;
                mPointerControl.disappear();
                Toast.makeText(mService, "Dpad Mode", Toast.LENGTH_SHORT).show();
                return true;
            } else {
                // mouse is disabled, enable it, reset it and show it
                this.isEnabled = true;
                mPointerControl.reset();
                mPointerControl.reappear();
                Toast.makeText(mService, "Mouse/Scroll", Toast.LENGTH_SHORT).show();
            }
        }

        if (!isEnabled) {
            // mouse is disabled, don't do anything and let the system consume this event
            return false;
        }
        boolean consumed = false;
        if (keyEvent.getAction() == KeyEvent.ACTION_DOWN){
            if (scrollCodeMap.containsKey(keyEvent.getKeyCode())) {
                final int kc = keyEvent.getKeyCode();
                // MOD: Scroll 模式与 Mouse 模式合并 —— 每次按方向键先自动判断该卷动还是该移动游标
                final boolean autoScroll = !isInScrollMode && !colorSet.contains(kc) && shouldAutoScroll(kc);
                if (isInScrollMode || colorSet.contains(kc) || autoScroll)
                    attachGesture(mPointerControl.getPointerLocation(), scrollCodeMap.get(kc));
                else if (!isInScrollMode && stuckAtSide != 0 && kc == stuckAtSide)
                    createSwipeForSingle(mPointerControl.getPointerLocation(), scrollCodeMap.get(kc));
                else if (movementCodeMap.containsKey(kc))
                    attachTimer(movementCodeMap.get(kc));
                consumed = true;
            }
            else if(keyEvent.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER) {
                // just consume this event to prevent propagation
                DPAD_Center_Init_Point = new Point((int) mPointerControl.getPointerLocation().x, (int) mPointerControl.getPointerLocation().y);
                DPAD_SELECT_PRESSED = true;
                consumed = true;
            }
        }
        else if (keyEvent.getAction() == KeyEvent.ACTION_UP) {
            // key released, cancel any ongoing effects and clean-up
            // since bossKey is also now a part of this stuff, consume it if events enabled
            if (actionableKeyMap.contains(keyEvent.getKeyCode())
                    || keyEvent.getKeyCode() == bossKey) {
                detachPreviousTimer();
                consumed = true;
            }
            else if (keyEvent.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER) {
                DPAD_SELECT_PRESSED = false;
                detachPreviousTimer();
//                if (keyEvent.getEventTime() - keyEvent.getDownTime() > 500) {
                    // unreliable long click event if button was pressed for more than 500 ms
                int action = AccessibilityNodeInfo.ACTION_CLICK;
                Point pInt = new Point((int) mPointerControl.getPointerLocation().x, (int) mPointerControl.getPointerLocation().y);
                if (DPAD_Center_Init_Point.equals(pInt)) {
                    List<AccessibilityWindowInfo> windowList = mService.getWindows();
                    boolean wasIME = false, focused = false;
                    for (AccessibilityWindowInfo window : windowList) {
                        if (consumed || wasIME) {
                            break;
                        }
                        List<AccessibilityNodeInfo> nodeHierarchy = findNode(window.getRoot(), action, pInt);
                        for (int i = nodeHierarchy.size() - 1; i >= 0; i--) {
                            if (consumed || focused) {
                                break;
                            }
                            ;
                            AccessibilityNodeInfo hitNode = nodeHierarchy.get(i);
                            List<AccessibilityNodeInfo.AccessibilityAction> availableActions = hitNode.getActionList();
                            if (availableActions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)) {
                                focused = hitNode.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
                            }
                            if (hitNode.isFocused() && availableActions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SELECT)) {
                                hitNode.performAction(AccessibilityNodeInfo.ACTION_SELECT);
                            }
                            if (hitNode.isFocused() && availableActions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)) {
                                consumed = hitNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                            }
                            if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD && !(hitNode.getPackageName()).toString().contains("leankeyboard")) {
                                if (hitNode.getPackageName().equals("com.amazon.tv.ime") && keyEvent.getKeyCode() == KeyEvent.KEYCODE_BACK && helperContext != null) {
                                    InputMethodManager imm = (InputMethodManager) helperContext.getSystemService(Context.INPUT_METHOD_SERVICE);
                                    imm.toggleSoftInput(InputMethodManager.HIDE_IMPLICIT_ONLY, 0);
                                    consumed = wasIME = true;
                                } else {
                                    wasIME = true;
                                    consumed = hitNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                                }
                                break;
                            }

                            if ((hitNode.getPackageName().equals("com.google.android.tvlauncher")
                                    && availableActions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) {
                                if (hitNode.isFocusable()) {
                                    focused = hitNode.performAction(AccessibilityNodeInfo.FOCUS_INPUT);
                                }
                                consumed = hitNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                            }
                        }
                    }
                    if (!consumed && !wasIME) {
                        mService.dispatchGesture(createClick(mPointerControl.getPointerLocation(), keyEvent.getEventTime() - keyEvent.getDownTime()), null, null);
                    }
                }
                else{
                    //Implement Drag Function here
                }
            }
        }
        return consumed;
    }

    // ===== MOD 自动卷动：判断这一次方向键该卷动还是该移动 =====

    /**
     * 自动卷动总开关。可在 /data/data/io.github.virresh.matvt/shared_prefs/MATVT.xml
     * 里把 AUTO_SCROLL 改成 false 关掉（不必重刷，重启服务即生效）
     */
    private boolean isAutoScrollEnabled () {
        try {
            Context ctx = helperContext;
            if (ctx == null) return true;
            return ctx.getSharedPreferences("MATVT", Context.MODE_PRIVATE).getBoolean("AUTO_SCROLL", true);
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * MOD：只有「游标现在真的贴在该方向的萤幕边界」才改成卷动。
     *
     * 原本靠 PointerControl.stuckAtSide 这个全域旗标，但它在卷动分支里永远不会被清零
     * （只有 move() 会重置），一旦贴过一次边，之后整台机器就卡在卷动、游标再也动不了。
     * 改成每次按键即时看游标座标，天然自我复位。
     */
    private boolean shouldAutoScroll (int keyCode) {
        if (!isAutoScrollEnabled()) return false;
        PointF loc;
        try {
            loc = mPointerControl.getPointerLocation();
        } catch (Exception e) {
            return false;
        }
        if (loc == null) return false;
        int w = 1920, h = 1080;
        try {
            android.util.DisplayMetrics dm = mService.getResources().getDisplayMetrics();
            w = dm.widthPixels;
            h = dm.heightPixels;
        } catch (Exception ignored) { }
        final int TOL = 4;
        // 边界要跟 PointerControl.move() 的夹制范围一致：游标停在「画面高 - 游标边长」处，
        // 这样箭头整支还在画面上，同时仍判定为贴边
        final int margin = Math.max(1, PointerControl.cursorSize);
        boolean result;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                result = loc.y <= TOL;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                result = loc.y >= h - margin - TOL;
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                result = loc.x <= TOL;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                result = loc.x >= w - margin - TOL;
                break;
            default:
                return false;
        }
        if (result) Log.i(LOG_TAG, "auto-scroll key=" + keyCode + " at (" + (int) loc.x + "," + (int) loc.y + ")");
        return result;
    }

    private void setMouseModeEnabled(boolean enable) {
        if (enable) {
            // Enable Mouse Mode
            this.isEnabled = true;
            isInScrollMode = false;
            mPointerControl.reset();
            mPointerControl.reappear();
            Toast.makeText(mService, "Mouse Mode", Toast.LENGTH_SHORT).show();
        }
        else {
            // Disable Mouse Mode
            this.isEnabled = false;
            mPointerControl.disappear();
            Toast.makeText(mService, "D-Pad Mode", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Simple count down timer for checking keypress duration
     */
    private void waitToChange() {
        waitToChange = new CountDownTimer(800, 800) {
            @Override
            public void onTick(long l) { }
            @Override
            public void onFinish() {
                setMouseModeEnabled(!isEnabled);
            }
        };
        waitToChange.start();
    }

    //// below code is for supporting legacy devices as per my understanding of evia face cam source
    //// this is only used for long clicks here and isn't exactly something reliable
    //// leaving it in for reference just in case needed in future, because looking up face cam
    //// app's source might be a daunting task

    private List<AccessibilityNodeInfo> findNode (AccessibilityNodeInfo node, int action, Point pInt) {
        if (node == null) {
            node = mService.getRootInActiveWindow();
        }
        if (node == null) {
            Log.i(LOG_TAG, "Root Node ======>>>>>" + ((node != null) ? node.toString() : "null"));
        }
        List<AccessibilityNodeInfo> nodeInfos = new ArrayList<>();
        Log.i(LOG_TAG, "Node found ?" + ((node != null) ? node.toString() : "null"));
        node = findNodeHelper(node, action, pInt, nodeInfos);
        Log.i(LOG_TAG, "Node found ?" + ((node != null) ? node.toString() : "null"));
        Log.i(LOG_TAG, "Number of Nodes ?=>>>>> " + nodeInfos.size());
        return nodeInfos;
    }

    private AccessibilityNodeInfo findNodeHelper (AccessibilityNodeInfo node, int action, Point pInt, List<AccessibilityNodeInfo> nodeList) {
        if (node == null) {
            return null;
        }
        Rect tmp = new Rect();
        node.getBoundsInScreen(tmp);
        if (!tmp.contains(pInt.x, pInt.y)) {
            // node doesn't contain cursor
            return null;
        }
        // node contains cursor, add to node hierarchy
        nodeList.add(node);
        AccessibilityNodeInfo result = null;
        result = node;
//        if ((node.getActions() & action) != 0 && node != null) {
//            // possible to use this one, but keep searching children as well
//            nodeList.add(node);
//        }
        int childCount = node.getChildCount();
        for (int i=0; i<childCount; i++) {
            AccessibilityNodeInfo child = findNodeHelper(node.getChild(i), action, pInt, nodeList);
            if (child != null) {
                // always picks the last innermost clickable child
                result = child;
            }
        }
        return result;
    }

    /** Not used
     * Letting this stay here just in case the code needs porting back to an obsolete version
     * sometime in future
     //    private void attachActionable (final int action, final AccessibilityNodeInfo node) {
     //        if (previousRunnable != null) {
     //            detachPreviousTimer();
     //        }
     //        previousRunnable = new Runnable() {
     //            @Override
     //            public void run() {
     //                mPointerControl.reappear();
     //                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
     //                node.performAction(action);
     //                node.performAction(AccessibilityNodeInfo.ACTION_CLEAR_FOCUS);
     //                timerHandler.postDelayed(this, 30);
     //            }
     //        };
     //        timerHandler.postDelayed(previousRunnable, 0);
     //    }
     **/
}
