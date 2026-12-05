package io.github.virresh.matvt.engine.impl;

import android.graphics.PointF;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.NonNull;

import io.github.virresh.matvt.view.MouseCursorView;
import io.github.virresh.matvt.view.OverlayView;

public class PointerControl {
    private static String LOG_TAG = "POINTER_CONTROL";

    // constants
    public static int LEFT = 0;
    public static int UP = 1;
    public static int RIGHT = 2;
    public static int DOWN = 3;

    // Left, Up, Right, Down
    public static int[] dirX = {-1, 0, 1,  0};
    public static int[] dirY = { 0, -1, 0, 1};

    // pointer location in screen coordinates
    private final PointF mPointerLocation = new PointF();

    // view to display the pointer
    private final OverlayView mPointerLayerView;

    // cursor view
    private final MouseCursorView mCursorView;

    // constructor
    PointerControl(@NonNull OverlayView pv, MouseCursorView mv){
        mPointerLayerView = pv;
        mCursorView = mv;
        reset();
    }

    /**
     * Reset pointer location by centering it
     */
    public void reset () {
        mCursorView.updateFromPreferences();
        mPointerLocation.x = mPointerLayerView.getWidth() / 2f;
        mPointerLocation.y = mPointerLayerView.getHeight() / 2f;
        Log.i(LOG_TAG, "View W, H: " + mPointerLayerView.getWidth() + " " + mPointerLayerView.getHeight());
        Log.i(LOG_TAG, "Location X, Y: " + mPointerLocation.x + " " + mPointerLocation.y);
        mCursorView.updatePosition(mPointerLocation);
    }

    public void disappear () {
        if (mCursorView.getVisibility() == View.VISIBLE) {
            mCursorView.setVisibility(View.INVISIBLE);
        }
    }

    public void reappear () {
        if (mCursorView.getVisibility() == View.INVISIBLE) {
            mCursorView.setVisibility(View.VISIBLE);
        }
    }

    public static boolean isBordered = false;

    /**
     * MOD: 游标图示的边长（px），由 MouseCursorView 依 MOUSE_SIZE 设定。
     * 原本边界判定用整个画面宽高，游标座标＝图示左上角，推到最底一列时
     * 整张 50px 的箭头被画到画面外，看起来就是「鼠标消失」。
     */
    public static int cursorSize = 50;

    public void move (int direction, int momentum) {

        int movementX = (int) (dirX[direction] * ((momentum)));
        int movementY = (int) (dirY[direction] * ((momentum)));

        // free mode
        if (!isBordered) {
            mPointerLocation.x += movementX;
            if (mPointerLocation.x > mPointerLayerView.getWidth()) {
                mPointerLocation.x -= mPointerLayerView.getWidth();
            } else if (mPointerLocation.x < 0) {
                mPointerLocation.x += mPointerLayerView.getWidth();
            }

            mPointerLocation.y += movementY;
            if (mPointerLocation.y > mPointerLayerView.getHeight()) {
                mPointerLocation.y -= mPointerLayerView.getHeight();
            } else if (mPointerLocation.y < 0) {
                mPointerLocation.y += mPointerLayerView.getHeight();
            }
        }

        else {
            MouseEmulationEngine.stuckAtSide = 0;

            // 留出游标本身的宽高，让箭头整支留在画面内
            final int maxX = Math.max(0, mPointerLayerView.getWidth() - cursorSize);
            final int maxY = Math.max(0, mPointerLayerView.getHeight() - cursorSize);

            if (mPointerLocation.x + movementX >= 0 && mPointerLocation.x + movementX <= maxX)
                mPointerLocation.x += movementX;
            else {
                if (mPointerLocation.x < (maxX / 2f)) {
                    MouseEmulationEngine.stuckAtSide = KeyEvent.KEYCODE_DPAD_LEFT;
                    mPointerLocation.x = 0;
                }
                else {
                    MouseEmulationEngine.stuckAtSide = KeyEvent.KEYCODE_DPAD_RIGHT;
                    mPointerLocation.x = maxX;
                }
            }
            if (mPointerLocation.y + movementY >= 0 && mPointerLocation.y + movementY <= maxY)
                mPointerLocation.y += movementY;
            else {
                if (mPointerLocation.y < (maxY / 2f)) {
                    MouseEmulationEngine.stuckAtSide = KeyEvent.KEYCODE_DPAD_UP;
                    mPointerLocation.y = 0;
                } else {
                    MouseEmulationEngine.stuckAtSide = KeyEvent.KEYCODE_DPAD_DOWN;
                    mPointerLocation.y = maxY;
                }
            }
        }

        mCursorView.updatePosition(mPointerLocation);
    }

    @NonNull
    PointF getPointerLocation() {
        return mPointerLocation;
    }

    PointF getCenterPointOfView() {
        return new PointF(mPointerLayerView.getWidth() / 2f,mPointerLayerView.getWidth() / 2f);
    }
}