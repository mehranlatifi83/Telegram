package org.telegram.ui.Components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.util.List;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.utils.roundvideo.RoundVideoShapes;

/**
 * The shapes island: closed, a 52 dp glass circle with the
 * chosen shape's outline (lines 1.66); a tap opens it to the left into a 184 dp capsule with the four shapes (40 dp
 * each, inset 6), the chosen one filled blue, the others outlines coming out from behind it (spring 0.38 s, bounce
 * 0.2). A tap on a shape chooses it; the island closes 3 s after a choice, 4 s without one, or on a tap elsewhere.
 * The view itself is as wide as the open island; it draws its glass at the current width from its right edge.
 */
public class VideoMessageShapeIsland extends View {

    public interface Listener {
        void onShapeSelected(int shape);

        void onOpenChanged(float openWidthPx, boolean open);
    }

    public static final int CLOSED_DP = 44, OPEN_DP = 160;

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private BlurredBackgroundDrawable glass;
    private Listener listener;
    private int selected;
    private boolean open;
    private float openK, openV;
    private long lastMs;
    private int idle = 0xFF404040, accent = 0xFF2C9BF0;
    private final Runnable closeRunnable = () -> {
        if (!AndroidUtilities.isAccessibilityTouchExplorationEnabled() && !hasFocus()) setOpen(false);
    };
    private final ExploreByTouchHelper accessibilityHelper = new ShapeAccessibilityHelper();

    public VideoMessageShapeIsland(Context context) {
        super(context);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(AndroidUtilities.dpf2(1.6f));
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        ViewCompat.setAccessibilityDelegate(this, accessibilityHelper);
    }

    public void setGlass(BlurredBackgroundDrawable glass) {
        this.glass = glass;
        invalidate();
    }

    public void setColors(int idle, int accent) {
        this.idle = idle;
        this.accent = accent;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setSelected(int shape) {
        selected = Math.max(0, Math.min(RoundVideoShapes.COUNT - 1, shape));
        accessibilityHelper.invalidateRoot();
        invalidate();
    }

    public int getSelectedShape() {
        return selected;
    }

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        if (this.open == open) return;
        this.open = open;
        removeCallbacks(closeRunnable);
        if (open && !AndroidUtilities.isAccessibilityTouchExplorationEnabled() && !hasFocus()) postDelayed(closeRunnable, 4000);
        accessibilityHelper.invalidateRoot();
        lastMs = 0;
        invalidate();
        if (listener != null) listener.onOpenChanged(AndroidUtilities.dp(OPEN_DP), open);
    }

    /** The island's current width (the row makes room for it). */
    public float currentWidth() {
        return AndroidUtilities.dp(CLOSED_DP) + (AndroidUtilities.dp(OPEN_DP) - AndroidUtilities.dp(CLOSED_DP)) * openK;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final long now = SystemClock.uptimeMillis();
        final float dt = lastMs == 0 ? 1f / 60f : Math.min(0.033f, (now - lastMs) / 1000f);
        lastMs = now;
        // spring 0.38 s, bounce 0.2 (damping 0.8)
        final float w0 = (float) (2 * Math.PI / 0.38f), target = open ? 1f : 0f;
        openV += (w0 * w0 * (target - openK) - 2f * 0.8f * w0 * openV) * dt;
        openK += openV * dt;
        final boolean moving = Math.abs(openK - target) > 0.001f || Math.abs(openV) > 0.01f;
        if (!moving) {
            openK = target;
            openV = 0;
        }
        final float h = AndroidUtilities.dp(CLOSED_DP), inset = AndroidUtilities.dp(3);
        final float width = currentWidth();
        final float right = getWidth() - inset, left = right - width + inset * 0f;
        final float top = (getHeight() - h) / 2f;
        if (glass != null) {
            glass.setRadius(h / 2f);
            glass.setBounds((int) (right - width), (int) top, (int) right, (int) (top + h));
            glass.draw(canvas);
        }
        final float cy = top + h / 2f;
        final float slot = AndroidUtilities.dp(34), pad = AndroidUtilities.dp(5);
        // the shapes: the chosen one at the right end when closed; open, all four from the left, each 40 dp + room
        final float glyphR = AndroidUtilities.dpf2(8.7f);
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < RoundVideoShapes.COUNT; i++) {
                final boolean isSel = i == selected;
                if ((pass == 1) != isSel) continue; // the chosen one on top
                final float openX = right - width + pad + slot / 2f + (width - pad * 2 - slot) * (RoundVideoShapes.COUNT == 1 ? 0 : (float) i / (RoundVideoShapes.COUNT - 1));
                final float closedX = right - h / 2f;
                final float x = closedX + (openX - closedX) * openK;
                final float alpha = isSel ? 1f : Math.max(0f, Math.min(1f, openK * 1.4f - 0.2f));
                if (alpha <= 0) continue;
                RoundVideoShapes.outline(path, RoundVideoShapes.profile(i), x, cy, i == RoundVideoShapes.HEXAGON ? glyphR * 0.9f : glyphR);
                if (isSel && openK > 0.02f) {
                    fill.setColor(accent);
                    fill.setAlpha((int) (255 * openK));
                    canvas.drawPath(path, fill);
                }
                stroke.setColor(isSel ? ColorUtils.blendARGB(idle, accent, openK) : idle);
                stroke.setAlpha((int) (255 * alpha));
                canvas.drawPath(path, stroke);
            }
        }
        if (moving) invalidate();
    }

    private void selectShape(int shape) {
        if (shape == selected) return;
        setSelected(shape);
        if (listener != null) listener.onShapeSelected(shape);
        try {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Exception ignore) {}
    }

    private String shapeName(int shape) {
        final int id;
        switch (shape) {
            case RoundVideoShapes.HEART: id = R.string.AccDescrRoundVideoHeart; break;
            case RoundVideoShapes.HEXAGON: id = R.string.AccDescrRoundVideoHexagon; break;
            case RoundVideoShapes.SQUIRCLE: id = R.string.AccDescrRoundVideoSquircle; break;
            default: id = R.string.PaintCircle; break;
        }
        return LocaleController.getString(id);
    }

    private Rect shapeBounds(int shape) {
        final float right = getWidth() - AndroidUtilities.dp(3);
        final float width = AndroidUtilities.dp(open ? OPEN_DP : CLOSED_DP);
        final float left = right - width;
        final float pad = AndroidUtilities.dp(5);
        final float inner = width - 2 * pad;
        final float l = !open || shape == 0 ? left : left + pad + inner * ((shape - .5f) / (RoundVideoShapes.COUNT - 1));
        final float r = !open || shape == RoundVideoShapes.COUNT - 1 ? right : left + pad + inner * ((shape + .5f) / (RoundVideoShapes.COUNT - 1));
        return new Rect((int) l, 0, (int) Math.ceil(r), getHeight());
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        return accessibilityHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return accessibilityHelper.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (accessibilityHelper != null) accessibilityHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
    }

    private final class ShapeAccessibilityHelper extends ExploreByTouchHelper {
        ShapeAccessibilityHelper() {
            super(VideoMessageShapeIsland.this);
        }

        @Override
        protected int getVirtualViewAt(float x, float y) {
            if (!isEnabled()) return INVALID_ID;
            if (!open) return shapeBounds(selected).contains((int) x, (int) y) ? selected : INVALID_ID;
            for (int i = 0; i < RoundVideoShapes.COUNT; i++) {
                if (shapeBounds(i).contains((int) x, (int) y)) return i;
            }
            return INVALID_ID;
        }

        @Override
        protected void getVisibleVirtualViews(@NonNull List<Integer> ids) {
            if (!isEnabled()) return;
            if (open) {
                for (int i = 0; i < RoundVideoShapes.COUNT; i++) ids.add(i);
            } else {
                ids.add(selected);
            }
        }

        @Override
        protected void onPopulateNodeForVirtualView(int id, @NonNull AccessibilityNodeInfoCompat info) {
            info.setBoundsInParent(shapeBounds(id));
            final boolean available = isEnabled() && (open || id == selected);
            info.setEnabled(available);
            info.setFocusable(available);
            info.setClickable(available);
            if (!available) {
                info.setText(shapeName(id));
                info.setVisibleToUser(false);
                return;
            }
            if (open) {
                info.setClassName("android.widget.RadioButton");
                info.setText(shapeName(id));
                info.setCheckable(true);
                info.setChecked(id == selected);
                info.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
                info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_COLLAPSE);
            } else {
                info.setClassName("android.widget.Button");
                info.setText(LocaleController.formatString(R.string.AccDescrRoundVideoShape, shapeName(selected)));
                info.addAction(new AccessibilityNodeInfoCompat.AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CLICK, LocaleController.getString(R.string.Open)));
            }
        }

        @Override
        protected boolean onPerformActionForVirtualView(int id, int action, Bundle arguments) {
            if (!isEnabled() || id < 0 || id >= RoundVideoShapes.COUNT) return false;
            if (action == AccessibilityNodeInfoCompat.ACTION_COLLAPSE && open) {
                setOpen(false);
                return true;
            }
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false;
            if (!open) {
                if (id != selected) return false;
                setOpen(true);
            } else {
                selectShape(id);
            }
            removeCallbacks(closeRunnable);
            return true;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final float h = AndroidUtilities.dp(CLOSED_DP);
        final float right = getWidth() - AndroidUtilities.dp(3), width = currentWidth();
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            return event.getX() >= right - width - AndroidUtilities.dp(4);
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            if (!open) {
                setOpen(true);
            } else {
                final float pad = AndroidUtilities.dp(5), slot = AndroidUtilities.dp(34);
                final float rel = (event.getX() - (right - width + pad)) / Math.max(1f, width - pad * 2);
                final int i = Math.max(0, Math.min(RoundVideoShapes.COUNT - 1, Math.round(rel * (RoundVideoShapes.COUNT - 1))));
                if (i != selected) {
                    selectShape(i);
                    removeCallbacks(closeRunnable);
                    if (!AndroidUtilities.isAccessibilityTouchExplorationEnabled() && !hasFocus()) postDelayed(closeRunnable, 2800);
                } else {
                    setOpen(false);
                }
            }
            invalidate();
            return true;
        }
        return true;
    }
}
