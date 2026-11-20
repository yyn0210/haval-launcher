package com.janeluo.launcher.ui.voice;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.janeluo.launcher.util.Ui;

/**
 * 对话卡顶部下滑关闭把手。
 *
 * 只有把手区域（72×36）响应下滑，对话区仍由 ScrollView 正常滚动；
 * 卡片侧根据位移跟手并决定关闭/回弹，避免手势与列表滚动互相抢占。
 */
public final class VoiceDragHandle extends FrameLayout {
    public interface Listener {
        void onDrag(float dy);
        void onRelease(float dy);
    }

    private final Listener listener;
    private float downRawY;
    private float lastDy;

    public VoiceDragHandle(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        setClickable(true);

        View pill = new View(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(VoicePalette.dark() ? 0x59FFFFFF : 0x33000000);
        bg.setCornerRadius(Ui.px(3));
        pill.setBackground(bg);
        LayoutParams lp = new LayoutParams(Ui.px(44), Ui.px(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Ui.px(8);
        addView(pill, lp);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawY = e.getRawY();
                lastDy = 0f;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                lastDy = Math.max(0f, e.getRawY() - downRawY);
                if (listener != null) listener.onDrag(lastDy);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (listener != null) listener.onRelease(lastDy);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }
}
