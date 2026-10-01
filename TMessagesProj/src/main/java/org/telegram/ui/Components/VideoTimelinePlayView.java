/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Stories.recorder.TimelineView;

import java.io.File;
import java.util.ArrayList;

public class VideoTimelinePlayView extends View {

    private long videoLength;
    private int videoWidth, videoHeight;
    private float progressLeft;
    private float progressRight = 1;
    private float progressPreview;
    private boolean pressedLeft;
    private boolean pressedRight;
    private boolean pressedPlay;
    private float playProgress = 0.5f;
    private float pressDx;
    private float downX, lastX;
    private float downPlayProgress;
    private boolean heldStopped;
    private boolean movedBeyondSlop;
    private String videoPath;
    private long videoPathOffset;
    private TimelineDetailFrames detailFrames;
    private final Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TimelinePrecisionZoom precisionZoom = new TimelinePrecisionZoom(this, this::onPrecisionPan);
    private final TimelineTimeHint timeHint = new TimelineTimeHint(this);
    private final Runnable precisionLongPress = this::startPrecisionMode;
    private boolean isLivePhoto;
    private ParcelFileDescriptor fd;
    private MediaMetadataRetriever mediaMetadataRetriever;
    private VideoTimelineViewDelegate delegate;
    private ArrayList<BitmapFrame> frames = new ArrayList<>();
    private AsyncTask<Integer, Integer, Bitmap> currentTask;
    private static final Object sync = new Object();
    private long frameTimeOffset;
    private int frameWidth;
    private int frameHeight;
    private int framesToLoad;
    private float maxProgressDiff = 1.0f;
    private float minProgressDiff = 0.0f;
    private RectF rect3 = new RectF();
    private Drawable drawableLeft;
    private Drawable drawableRight;
    private int lastWidth;
    private int currentMode = MODE_VIDEO;

    Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private ArrayList<android.graphics.Rect> exclusionRects = new ArrayList<>();
    private android.graphics.Rect exclustionRect = new Rect();

    public final static int MODE_VIDEO = 0;
    public final static int MODE_AVATAR = 1;

    public interface VideoTimelineViewDelegate {
        void onLeftProgressChanged(float progress);
        void onRightProgressChanged(float progress);
        void onPlayProgressChanged(float progress);
        void didStartDragging(int type);
        void didStopDragging(int type);
    }

    public static int TYPE_LEFT = 0;
    public static int TYPE_RIGHT = 1;
    public static int TYPE_PROGRESS = 2;

    private final Paint whitePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint yellowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cutPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // The visual precision zoom is a way to move a handle by small amounts. Its
    // accessible equivalent is a pair of explicit fine actions and an absolute,
    // fractional-second SeekBar value, without having to hold and drag a finger.
    private static final int TRIM_START = 1, TRIM_END = 2, PLAYHEAD = 3;
    private static final long TRIM_STEP_MS = 1000, TRIM_FINE_STEP_MS = 100;
    private final TrimAccessibilityHelper trimAccessibility = new TrimAccessibilityHelper(this);

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        return trimAccessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        final int id = trimAccessibility.getKeyboardFocusedVirtualViewId();
        if (canTrimForAccessibility() && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                && (id == TRIM_START || id == TRIM_END || id == PLAYHEAD)) {
            final int key = event.getKeyCode();
            if (key == android.view.KeyEvent.KEYCODE_DPAD_LEFT || key == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                final long step = event.isShiftPressed() ? TRIM_FINE_STEP_MS : TRIM_STEP_MS;
                trimAccessibility.adjust(id, trimTime(id) + (key == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ? step : -step));
                return true;
            }
        }
        return trimAccessibility.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (trimAccessibility != null) {
            trimAccessibility.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        }
    }

    private boolean canTrimForAccessibility() {
        return mediaMetadataRetriever != null && videoLength > 0 && stripWidth() > 0 && getMeasuredHeight() > 0;
    }

    private long trimTime(int id) {
        return Math.round((double) (id == TRIM_START ? progressLeft : id == TRIM_END ? progressRight : playProgress) * videoLength);
    }

    private float minTrimProgress(int id) {
        return id == TRIM_END ? Math.min(1, progressLeft + minSelectDiff()) : id == PLAYHEAD ? progressLeft : 0;
    }

    private float maxTrimProgress(int id) {
        return id == TRIM_START ? Math.max(0, progressRight - minSelectDiff()) : id == PLAYHEAD ? progressRight : 1;
    }

    private boolean moveTrimForAccessibility(int id, long value) {
        if (!canTrimForAccessibility() || pressedLeft || pressedRight || pressedPlay) return false;
        final float progress = Utilities.clamp(value / (float) videoLength, maxTrimProgress(id), minTrimProgress(id));
        if (Math.round((double) progress * videoLength) == trimTime(id)) return false;
        precisionZoom.reset();
        final float beforeLeft = progressLeft, beforeRight = progressRight, beforePlay = playProgress;
        final float oldPressDx = pressDx;
        final boolean oldHeldStopped = heldStopped;
        final int type = id == TRIM_START ? TYPE_LEFT : id == TRIM_END ? TYPE_RIGHT : TYPE_PROGRESS;
        if (delegate != null) delegate.didStartDragging(type);
        try {
            // Call the very same path as a drag, including minSelectDiff(), the
            // maximum duration and selection/playhead constraints.
            pressedLeft = id == TRIM_START;
            pressedRight = id == TRIM_END;
            pressedPlay = id == PLAYHEAD;
            pressDx = 0;
            dragProgress(progress);
        } finally {
            pressedLeft = pressedRight = pressedPlay = false;
            pressDx = oldPressDx;
            heldStopped = oldHeldStopped;
            if (delegate != null) delegate.didStopDragging(type);
        }
        return beforeLeft != progressLeft || beforeRight != progressRight || beforePlay != playProgress;
    }

    private CharSequence trimText(int id) {
        final long ms = Math.max(0, trimTime(id));
        final String time = String.format(java.util.Locale.US, "%d:%02d.%02d", ms / 60000, ms / 1000 % 60, ms / 10 % 100);
        return LocaleController.formatString(id == TRIM_START ? R.string.AccDescrVideoTrimStart :
                id == TRIM_END ? R.string.AccDescrVideoTrimEnd : R.string.AccDescrVideoTrimPosition, time);
    }

    private class TrimAccessibilityHelper extends ExploreByTouchHelper {
        TrimAccessibilityHelper(View host) {
            super(host);
        }

        private float handleX(int id) {
            return progressToX(id == TRIM_START ? progressLeft : id == TRIM_END ? progressRight : playProgress);
        }

        private void bounds(int id, Rect out) {
            final int w = getMeasuredWidth();
            final int x = (int) Utilities.clamp(handleX(id), w - 1, 0);
            out.set(Math.max(0, x - dp(16)), 0, Math.min(w, x + dp(16)), getMeasuredHeight());
            if (out.right <= out.left) out.right = out.left + 1;
        }

        @Override
        protected int getVirtualViewAt(float x, float y) {
            if (!canTrimForAccessibility() || x < 0 || x >= getMeasuredWidth() || y < 0 || y >= getMeasuredHeight()) return INVALID_ID;
            final float left = Math.abs(x - handleX(TRIM_START));
            final float right = Math.abs(x - handleX(TRIM_END));
            final float play = Math.abs(x - handleX(PLAYHEAD));
            return left <= right && left <= play ? TRIM_START : right <= play ? TRIM_END : PLAYHEAD;
        }

        @Override
        protected void getVisibleVirtualViews(java.util.List<Integer> ids) {
            if (canTrimForAccessibility()) {
                ids.add(TRIM_START);
                ids.add(PLAYHEAD);
                ids.add(TRIM_END);
            }
        }

        @Override
        protected void onPopulateNodeForVirtualView(int id, @NonNull AccessibilityNodeInfoCompat info) {
            final Rect rect = new Rect();
            if (!canTrimForAccessibility() || (id != TRIM_START && id != TRIM_END && id != PLAYHEAD)) {
                info.setContentDescription("");
                info.setBoundsInParent(new Rect(0, 0, 1, 1));
                info.setVisibleToUser(false);
                return;
            }
            info.setClassName("android.widget.SeekBar");
            info.setContentDescription(trimText(id));
            final float min = minTrimProgress(id) * videoLength / 1000f;
            final float max = Math.max(min, maxTrimProgress(id) * videoLength / 1000f);
            final float value = Utilities.clamp(trimTime(id) / 1000f, max, min);
            info.setRangeInfo(AccessibilityNodeInfoCompat.RangeInfoCompat.obtain(
                    AccessibilityNodeInfoCompat.RangeInfoCompat.RANGE_TYPE_FLOAT, min, max, value));
            if (max > min) {
                info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SET_PROGRESS);
                if (trimTime(id) < Math.round(max * 1000d)) {
                    info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD);
                    info.addAction(new AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.acc_video_trim_finer_forward, LocaleController.getString(R.string.AccDescrVideoTrimFineForward)));
                }
                if (trimTime(id) > Math.round(min * 1000d)) {
                    info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD);
                    info.addAction(new AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.acc_video_trim_finer_backward, LocaleController.getString(R.string.AccDescrVideoTrimFineBackward)));
                }
                info.setScrollable(true);
            }
            bounds(id, rect);
            info.setBoundsInParent(rect);
        }

        private boolean adjust(int id, long value) {
            if (!moveTrimForAccessibility(id, value)) return false;
            invalidateRoot(); // the other handle and the playhead may also have moved
            AndroidUtilities.makeAccessibilityAnnouncement(trimText(id));
            return true;
        }

        @Override
        protected boolean onPerformActionForVirtualView(int id, int action, @Nullable Bundle arguments) {
            if (!canTrimForAccessibility() || (id != TRIM_START && id != TRIM_END && id != PLAYHEAD)) return false;
            if (action == AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SET_PROGRESS.getId()) {
                if (arguments == null || !arguments.containsKey(AccessibilityNodeInfoCompat.ACTION_ARGUMENT_PROGRESS_VALUE)) return false;
                final float seconds = arguments.getFloat(AccessibilityNodeInfoCompat.ACTION_ARGUMENT_PROGRESS_VALUE);
                if (Float.isNaN(seconds) || Float.isInfinite(seconds)) return false;
                return adjust(id, Math.round(seconds * 1000d));
            }
            if (action == AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD) {
                return adjust(id, trimTime(id) + (action == AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD ? TRIM_STEP_MS : -TRIM_STEP_MS));
            }
            if (action == R.id.acc_video_trim_finer_forward || action == R.id.acc_video_trim_finer_backward) {
                return adjust(id, trimTime(id) + (action == R.id.acc_video_trim_finer_forward ? TRIM_FINE_STEP_MS : -TRIM_FINE_STEP_MS));
            }
            return false;
        }
    }

    public VideoTimelinePlayView(Context context) {
        super(context);
        ViewCompat.setAccessibilityDelegate(this, trimAccessibility);
        whitePaint.setColor(0xffffffff);
        yellowPaint.setColor(0xffffff00);
        shadowPaint.setColor(0x26000000);
        dimPaint.setColor(0x4d000000);
        cutPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        handlePaint.setColor(0xff000000);
        exclusionRects.add(exclustionRect);
    }

    public float getProgress() {
        return playProgress;
    }

    public float getLeftProgress() {
        return progressLeft;
    }

    public float getRightProgress() {
        return progressRight;
    }

    public float getProgressOf(int type) {
        if (type == TYPE_LEFT) {
            return getLeftProgress();
        } else if (type == TYPE_PROGRESS) {
            return getProgress();
        } else if (type == TYPE_RIGHT) {
            return getRightProgress();
        }
        return 0;
    }

    public void setMinProgressDiff(float value) {
        minProgressDiff = value;
    }

    /** The shortest selection as a progress share: the set minimum, but never under {@link TimelineView#MIN_SELECT_DURATION}. */
    private float minSelectDiff() {
        final float min = videoLength > 0 ? Math.max(minProgressDiff, TimelineView.MIN_SELECT_DURATION / (float) videoLength) : minProgressDiff;
        return Math.min(min, 1f);
    }

    public void setMode(int mode) {
        if (currentMode == mode) {
            return;
        }
        currentMode = mode;
        invalidate();
        trimAccessibility.invalidateRoot();
    }

    public void setMaxProgressDiff(float value) {
        maxProgressDiff = value;
        if (progressRight - progressLeft > maxProgressDiff) {
            progressRight = progressLeft + maxProgressDiff;
            invalidate();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (Build.VERSION.SDK_INT >= 29) {
            exclustionRect.set(left, 0, right, getMeasuredHeight());
            setSystemGestureExclusionRects(exclusionRects);
        }
    }

    private float stripLeft() {
        return dpf2(12) + dp(10);
    }

    private float stripWidth() {
        return getMeasuredWidth() - stripLeft() * 2;
    }

    private float progressToX(float progress) {
        return stripLeft() + stripWidth() * precisionZoom.toScreen(progress);
    }

    private float xToProgress(float x) {
        final float width = stripWidth();
        return width <= 0 ? 0 : precisionZoom.fromScreen((x - stripLeft()) / width);
    }

    /** The trim handle under the touch-down point: TYPE_LEFT, TYPE_RIGHT or -1. */
    private int trimHandleAt(float x) {
        final float startX = progressToX(progressLeft);
        final float endX = progressToX(progressRight);
        final int additionWidth = dp(16);
        final boolean onLeft = startX - additionWidth <= x && x <= Math.min(startX + additionWidth, endX);
        final boolean onRight = endX - additionWidth <= x && x <= endX + additionWidth;
        if (onLeft && onRight) {
            return Math.abs(x - startX) <= Math.abs(x - endX) ? TYPE_LEFT : TYPE_RIGHT;
        }
        return onLeft ? TYPE_LEFT : onRight ? TYPE_RIGHT : -1;
    }

    /** The playhead has no precision mode: a long press on it takes the trim handle it covers, if any. */
    private boolean switchPlayToTrimHandle() {
        final int handle = trimHandleAt(downX);
        if (handle == -1) {
            return false;
        }
        if (playProgress != downPlayProgress) {
            playProgress = downPlayProgress;
            if (delegate != null) {
                delegate.onPlayProgressChanged(playProgress);
            }
        }
        pressedPlay = false;
        if (delegate != null) {
            // No didStopDragging(TYPE_PROGRESS): it would resume playback under the held handle; the handle's own stop does that.
            delegate.didStartDragging(handle);
        }
        if (handle == TYPE_LEFT) {
            pressedLeft = true;
            pressDx = lastX - progressToX(progressLeft);
        } else {
            pressedRight = true;
            pressDx = lastX - progressToX(progressRight);
        }
        return true;
    }

    private void startPrecisionMode() {
        if (pressedPlay && !switchPlayToTrimHandle()) {
            return;
        }
        final float anchor;
        if (pressedLeft) {
            anchor = progressLeft;
        } else if (pressedRight) {
            anchor = progressRight;
        } else {
            return;
        }
        timeHint.hideTip();
        precisionZoom.start(anchor, TimelinePrecisionZoom.factorFor(videoLength));
        precisionZoom.setFinger(lastX, stripLeft(), stripWidth());
        precisionZoom.onHeldTime(heldTimeMs(), false);
        updateTimeHint();
    }

    /** The container that shows the time over a dragged handle. */
    public void setTimeHintContainer(ViewGroup container) {
        timeHint.setHost(container);
    }

    /**
     * The drag is absolute, so a free handle is always under the finger; only one stopped by a limit can leave the
     * zoomed window. Moving the window for a free handle would feed back into the next drag and race the edge pan.
     */
    private void keepHeldHandleVisible() {
        if (!heldStopped) {
            return;
        }
        if (pressedLeft) {
            precisionZoom.keepVisible(progressLeft);
        } else if (pressedRight) {
            precisionZoom.keepVisible(progressRight);
        } else if (pressedPlay) {
            precisionZoom.keepVisible(playProgress);
        }
    }

    private void onPrecisionPan(float dx) {
        dragTo(lastX);
        keepHeldHandleVisible();
        precisionZoom.onHeldTime(heldTimeMs(), true);
        updateTimeHint();
    }

    private long heldTimeMs() {
        final float progress = pressedLeft ? progressLeft : pressedRight ? progressRight : playProgress;
        return (long) (progress * videoLength);
    }

    private void updateTimeHint() {
        if (!precisionZoom.isActive() && !movedBeyondSlop) {
            timeHint.hide();
            return;
        }
        final float progress;
        float x;
        if (pressedLeft) {
            progress = progressLeft;
            x = progressToX(progress) - dpf2(5);
        } else if (pressedRight) {
            progress = progressRight;
            x = progressToX(progress) + dpf2(5);
        } else if (pressedPlay) {
            progress = playProgress;
            x = progressToX(progress);
        } else {
            timeHint.hide();
            return;
        }
        final long selection = precisionZoom.isActive() && !pressedPlay ? (long) ((progressRight - progressLeft) * videoLength) : -1;
        timeHint.show(x, dp(2), (long) (progress * videoLength), selection);
    }

    private void cancelPrecisionLongPress() {
        AndroidUtilities.cancelRunOnUIThread(precisionLongPress);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event == null) {
            return false;
        }
        final float x = event.getX();
        final float y = event.getY();

        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            if (mediaMetadataRetriever == null) {
                return false;
            }
            precisionZoom.reset();
            final float startX = progressToX(progressLeft);
            final float playX = progressToX(playProgress);
            final float endX = progressToX(progressRight);
            final int additionWidth = dp(16);
            final int additionWidthPlay = dp(8);
            final boolean inside = y >= 0 && y <= getMeasuredHeight();
            if (endX != startX && playX - additionWidthPlay <= x && x <= playX + additionWidthPlay && inside) {
                if (delegate != null) {
                    delegate.didStartDragging(TYPE_PROGRESS);
                }
                pressedPlay = true;
                pressDx = x - playX;
            } else if (startX - additionWidth <= x && x <= Math.min(startX + additionWidth, endX) && inside) {
                if (delegate != null) {
                    delegate.didStartDragging(TYPE_LEFT);
                }
                pressedLeft = true;
                pressDx = x - startX;
            } else if (endX - additionWidth <= x && x <= endX + additionWidth && inside) {
                if (delegate != null) {
                    delegate.didStartDragging(TYPE_RIGHT);
                }
                pressedRight = true;
                pressDx = x - endX;
            } else if (startX <= x && x <= endX && inside) {
                if (delegate != null) {
                    delegate.didStartDragging(TYPE_PROGRESS);
                }
                pressedPlay = true;
                playProgress = xToProgress(x);
                if (delegate != null) {
                    delegate.onPlayProgressChanged(playProgress);
                }
                pressDx = 0;
            } else {
                return true;
            }
            downX = lastX = x;
            downPlayProgress = playProgress;
            timeHint.hideTip();
            movedBeyondSlop = false;
            cancelPrecisionLongPress();
            if (!pressedPlay || trimHandleAt(x) != -1) {
                AndroidUtilities.runOnUIThread(precisionLongPress, ViewConfiguration.getLongPressTimeout());
            }
            invalidate();
            return true;
        } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
            cancelPrecisionLongPress();
            if (!precisionZoom.isActive() && movedBeyondSlop && (pressedLeft || pressedRight) && TimelinePrecisionZoom.shouldShowTip()) {
                TimelinePrecisionZoom.markTipShown();
                timeHint.showTip(progressToX(pressedLeft ? progressLeft : progressRight), dp(2), LocaleController.getString(R.string.TimelinePrecisionTip));
            }
            precisionZoom.stop();
            timeHint.hide();
            movedBeyondSlop = false;
            if (pressedLeft) {
                if (delegate != null) {
                    delegate.didStopDragging(TYPE_LEFT);
                }
                pressedLeft = false;
                return true;
            } else if (pressedRight) {
                if (delegate != null) {
                    delegate.didStopDragging(TYPE_RIGHT);
                }
                pressedRight = false;
                return true;
            } else if (pressedPlay) {
                if (delegate != null) {
                    delegate.didStopDragging(TYPE_PROGRESS);
                }
                pressedPlay = false;
                return true;
            }
        } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
            final boolean fingerMoved = x != lastX;
            lastX = x;
            if (!precisionZoom.isActive() && Math.abs(x - downX) > AndroidUtilities.touchSlop) {
                cancelPrecisionLongPress();
                movedBeyondSlop = true;
            }
            if (precisionZoom.isActive()) {
                precisionZoom.setFinger(x, stripLeft(), stripWidth());
            }
            if (dragTo(x)) {
                keepHeldHandleVisible();
                precisionZoom.onHeldTime(heldTimeMs(), fingerMoved);
                updateTimeHint();
                return true;
            }
        }
        return true;
    }

    private boolean dragTo(float x) {
        float handleX = x - pressDx;
        if (precisionZoom.isActive()) {
            // Zoomed, a handle stays within the strip's usual bounds: past them the edge pan moves the strip instead.
            final float stripLeft = stripLeft();
            handleX = Utilities.clamp(handleX, stripLeft + stripWidth(), stripLeft);
        }
        final float progress = xToProgress(handleX);
        return dragProgress(progress);
    }

    private boolean dragProgress(float progress) {
        if (pressedPlay) {
            playProgress = Utilities.clamp(progress, progressRight, progressLeft);
            heldStopped = playProgress != progress;
            if (delegate != null) {
                delegate.onPlayProgressChanged(playProgress);
            }
            invalidate();
            return true;
        } else if (pressedLeft) {
            progressLeft = Utilities.clamp(progress, progressRight, 0);
            if (progressRight - progressLeft > maxProgressDiff) {
                progressRight = progressLeft + maxProgressDiff;
            } else if (progressRight - progressLeft < minSelectDiff()) {
                progressLeft = progressRight - minSelectDiff();
                if (progressLeft < 0) {
                    progressLeft = 0;
                }
            }
            heldStopped = progressLeft != progress;
            if (progressLeft > playProgress) {
                playProgress = progressLeft;
            } else if (progressRight < playProgress) {
                playProgress = progressRight;
            }
            if (delegate != null) {
                delegate.onLeftProgressChanged(progressLeft);
            }
            invalidate();
            return true;
        } else if (pressedRight) {
            progressRight = Utilities.clamp(progress, 1, progressLeft);
            if (progressRight - progressLeft > maxProgressDiff) {
                progressLeft = progressRight - maxProgressDiff;
            } else if (progressRight - progressLeft < minSelectDiff()) {
                progressRight = progressLeft + minSelectDiff();
                if (progressRight > 1.0f) {
                    progressRight = 1.0f;
                }
            }
            heldStopped = progressRight != progress;
            if (progressLeft > playProgress) {
                playProgress = progressLeft;
            } else if (progressRight < playProgress) {
                playProgress = progressRight;
            }
            if (delegate != null) {
                delegate.onRightProgressChanged(progressRight);
            }
            invalidate();
            return true;
        }
        return false;
    }

    public void setVideoPath(String path, long pathOffset, float left, float right, long livePhotoTimestampUs) {
        destroy();
        mediaMetadataRetriever = new MediaMetadataRetriever();
        isLivePhoto = pathOffset > 0;
        videoPath = path;
        videoPathOffset = pathOffset;
        progressLeft = left;
        progressRight = right;
        if (playProgress < progressLeft) {
            playProgress = progressLeft;
        } else if (playProgress > progressRight) {
            playProgress = progressRight;
        }
        try {
            if (pathOffset > 0) {
                final File file = new File(path);
                fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                mediaMetadataRetriever.setDataSource(fd.getFileDescriptor(), pathOffset, file.length() - pathOffset);
            } else {
                mediaMetadataRetriever.setDataSource(path);
            }
            String value;
            value = mediaMetadataRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (value != null) {
                videoLength = Long.parseLong(value);
            }
            value = mediaMetadataRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            if (value != null) {
                videoWidth = Integer.parseInt(value);
            }
            value = mediaMetadataRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            if (value != null) {
                videoHeight = Integer.parseInt(value);
            }
            value = mediaMetadataRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (value != null) {
                int orientation = Integer.parseInt(value);
                if (orientation == 90 || orientation == 270) {
                    int temp = videoWidth;
                    videoWidth = videoHeight;
                    videoHeight = temp;
                }
            }
            if (isLivePhoto) {
                progressPreview = (float) ((livePhotoTimestampUs / 1000.0) / videoLength);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        invalidate();
        trimAccessibility.invalidateRoot();
    }

    public long getLength() {
        return Math.max(1, videoLength);
    }

    public void setRightProgress(float value) {
        progressRight = value;
        if (delegate != null) {
            delegate.didStartDragging(TYPE_RIGHT);
        }
        if (delegate != null) {
            delegate.onRightProgressChanged(progressRight);
        }
        if (delegate != null) {
            delegate.didStopDragging(TYPE_RIGHT);
        }
        invalidate();
    }

    public void setLeftRightProgress(float left, float right) {
        progressRight = right;
        progressLeft = left;
        invalidate();
    }

    public void setDelegate(VideoTimelineViewDelegate delegate) {
        this.delegate = delegate;
    }

    private void reloadFrames(int frameNum) {
        if (mediaMetadataRetriever == null) {
            return;
        }
        if (frameNum == 0) {
            frameHeight = dp(38);
            float aspectRatio = 1;
            if (videoWidth != 0 && videoHeight != 0) {
                aspectRatio = videoWidth / (float) videoHeight;
            }
            aspectRatio = Utilities.clamp(aspectRatio, 4 / 3f, 9f / 16f);
            framesToLoad = Math.max(1, (int) Math.ceil((getMeasuredWidth() - dp(32)) / (frameHeight * aspectRatio)));
            frameWidth = (int) Math.ceil((float) (getMeasuredWidth() - dp(32)) / (float) framesToLoad);
            frameTimeOffset = videoLength / framesToLoad;
        }
        currentTask = new AsyncTask<Integer, Integer, Bitmap>() {
            private int frameNum = 0;

            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

            @Override
            protected Bitmap doInBackground(Integer... objects) {
                frameNum = objects[0];
                Bitmap bitmap = null;
                if (isCancelled()) {
                    return null;
                }
                try {
                    bitmap = mediaMetadataRetriever.getFrameAtTime(frameTimeOffset * frameNum * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (isCancelled()) {
                        return null;
                    }
                    if (bitmap != null) {
                        Bitmap result = Bitmap.createBitmap(frameWidth, frameHeight, bitmap.getConfig());
                        Canvas canvas = new Canvas(result);
                        float scaleX = (float) frameWidth / (float) bitmap.getWidth();
                        float scaleY = (float) frameHeight / (float) bitmap.getHeight();
                        float scale = Math.max(scaleX, scaleY);
                        int w = (int) (bitmap.getWidth() * scale);
                        int h = (int) (bitmap.getHeight() * scale);
                        Rect srcRect = new Rect(0, 0, bitmap.getWidth(), bitmap.getHeight());
                        Rect destRect = new Rect((frameWidth - w) / 2, (frameHeight - h) / 2, (frameWidth + w) / 2, (frameHeight + h) / 2);
                        canvas.drawBitmap(bitmap, srcRect, destRect, paint);
                        bitmap.recycle();
                        bitmap = result;
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
                return bitmap;
            }

            @Override
            protected void onPostExecute(Bitmap bitmap) {
                if (!isCancelled()) {
                    frames.add(new BitmapFrame(bitmap));
                    invalidate();
                    if (frameNum < framesToLoad) {
                        reloadFrames(frameNum + 1);
                    }
                }
            }
        };
        currentTask.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR, frameNum, null, null);
    }

    public void destroy() {
        cancelPrecisionLongPress();
        precisionZoom.reset();
        timeHint.hide();
        releaseDetailFrames();
        synchronized (sync) {
            try {
                if (fd != null) {
                    fd.close();
                    fd = null;
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            try {
                if (mediaMetadataRetriever != null) {
                    mediaMetadataRetriever.release();
                    mediaMetadataRetriever = null;
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        for (int a = 0; a < frames.size(); a++) {
            BitmapFrame bitmap = frames.get(a);
            if (bitmap != null && bitmap.bitmap != null) {
                bitmap.bitmap.recycle();
            }
        }
        frames.clear();
        if (currentTask != null) {
            currentTask.cancel(true);
            currentTask = null;
        }
        trimAccessibility.invalidateRoot();
    }

    public boolean isDragging() {
        return pressedPlay;
    }

    private final AnimatedFloat loopProgress = new AnimatedFloat(0, this, 0, 200, CubicBezierInterpolator.EASE_BOTH);
    public void setProgress(float value) {
        if (isLivePhoto && (value <= 0 || value >= 1)) {
            value = progressPreview;
        }
        float d = videoLength == 0 ? 0 : 240 / (float) videoLength;
        if (value < this.playProgress && value <= progressLeft + d && this.playProgress + d >= progressRight) {
            loopProgress.set(1, true);
        }
        playProgress = value;
        invalidate();
    }

    private TimelineDetailFrames getDetailFrames() {
        if (detailFrames == null && videoPath != null && frameWidth > 0 && frameHeight > 0) {
            detailFrames = new TimelineDetailFrames(this, videoPath, videoPathOffset, frameWidth, frameHeight, false);
        }
        return detailFrames;
    }

    private void releaseDetailFrames() {
        if (detailFrames != null) {
            detailFrames.release();
            detailFrames = null;
        }
    }

    public void clearFrames() {
        releaseDetailFrames();
        for (int a = 0; a < frames.size(); a++) {
            BitmapFrame frame = frames.get(a);
            if (frame != null && frame.bitmap != null) {
                frame.bitmap.recycle();
            }
        }
        frames.clear();
        if (currentTask != null) {
            currentTask.cancel(true);
            currentTask = null;
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        if (lastWidth != widthSize) {
            clearFrames();
            lastWidth = widthSize;
        }
    }

    private Path clipPath = new Path();
    private boolean hasBlur;

    @Override
    protected void onDraw(Canvas canvas) {
        precisionZoom.update();
        final float px = dpf2(12);
        final float width = getMeasuredWidth() - px * 2;
        final float startX = progressToX(progressLeft);
        final float endX = progressToX(progressRight);

        final float top = dp(2 + 4);
        final float end = top + dp(38);

        if (frames.isEmpty() && currentTask == null) {
            AndroidUtilities.rectTmp.set(px, top, px + width, end);
            if (customBlur()) {
                canvas.save();
                clipPath.rewind();
                clipPath.addRoundRect(AndroidUtilities.rectTmp, dp(6), dp(6), Path.Direction.CW);
                canvas.clipPath(clipPath);
                drawBlur(canvas, AndroidUtilities.rectTmp);
                canvas.restore();
            } else {
                canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(6), dp(6), dimPaint);
            }
            reloadFrames(0);
        } else {
            // Zoomed, the strip runs past the view's edges with no handles there: frames go edge to edge, square.
            final float zoomT = precisionZoom.getProgress();
            final float clipLeft = px * (1f - zoomT), clipRight = getMeasuredWidth() - clipLeft;
            final float clipRadius = dpf2(6) * (1f - zoomT);
            canvas.save();
            clipPath.rewind();
            AndroidUtilities.rectTmp.set(clipLeft, top, clipRight, end);
            clipPath.addRoundRect(AndroidUtilities.rectTmp, clipRadius, clipRadius, Path.Direction.CW);
            canvas.clipPath(clipPath);

            hasBlur = frames.size() < framesToLoad;
            if (!hasBlur) {
                for (int a = 0; a < frames.size(); a++) {
                    BitmapFrame bitmap = frames.get(a);
                    if (bitmap.bitmap == null) {
                        hasBlur = true;
                        break;
                    }
                }
            }
            if (hasBlur) {
                if (customBlur()) {
                    AndroidUtilities.rectTmp.set(clipLeft, top, clipRight + dp(4), end);
                    drawBlur(canvas, AndroidUtilities.rectTmp);
                } else {
                    canvas.drawRect(startX, top, endX, end, dimPaint);
                }
            }
            final float scale = precisionZoom.getScale();
            final float span = frameWidth * scale;
            final float stripLeft = stripLeft(), stripWidth = stripWidth();
            final TimelineDetailFrames detail = scale > 1f ? getDetailFrames() : null;
            final int factor = precisionZoom.getFactor();
            if (detail != null) {
                detail.setGrid(0, frameTimeOffset / (float) factor);
            }
            int wantedDetail = -1;
            int detailTiles = 0;
            float wantedDistance = Float.MAX_VALUE;
            for (int a = 0; a < frames.size(); a++) {
                BitmapFrame bitmap = frames.get(a);
                if (bitmap.bitmap == null) {
                    continue;
                }
                final float x = stripLeft + stripWidth * precisionZoom.toScreen((px + a * frameWidth - stripLeft) / stripWidth);
                if (x >= clipRight || x + span <= clipLeft) {
                    continue;
                }
                final float y = dp(2 + 4);
                Paint paint = null;
                if (bitmap.alpha != 1f) {
                    bitmap.alpha += 16f / 350f;
                    if (bitmap.alpha > 1f) {
                        bitmap.alpha = 1f;
                    } else {
                        invalidate();
                    }
                    bitmapPaint.setAlpha((int) (255 * CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(bitmap.alpha)));
                    paint = bitmapPaint;
                }
                if (scale <= 1f) {
                    canvas.drawBitmap(bitmap.bitmap, x, y, paint);
                    continue;
                }
                for (float tx = Math.max(x, x + (float) Math.floor((clipLeft - x) / frameWidth) * frameWidth); tx < x + span && tx < clipRight; tx += frameWidth) {
                    final boolean clip = tx + frameWidth > x + span;
                    if (clip) {
                        canvas.save();
                        canvas.clipRect(tx, top, x + span, end);
                    }
                    final int index = a * factor + Math.min(factor - 1, (int) (Math.round((tx - x) / frameWidth) * factor / scale));
                    detailTiles++;
                    final float detailAlpha = detail == null ? 0 : detail.getAlpha(index);
                    if (detailAlpha < 1f) {
                        canvas.drawBitmap(bitmap.bitmap, tx, y, paint);
                    }
                    if (detailAlpha > 0f) {
                        detailPaint.setAlpha((int) (0xFF * detailAlpha));
                        canvas.drawBitmap(detail.get(index), tx, y, detailPaint);
                    } else if (detail != null && precisionZoom.isActive() && detail.wants(index)) {
                        final float distance = Math.abs(tx + frameWidth / 2f - lastX);
                        if (distance < wantedDistance) {
                            wantedDistance = distance;
                            wantedDetail = index;
                        }
                    }
                    if (clip) {
                        canvas.restore();
                    }
                }
            }
            if (detail != null) {
                detail.ensureCapacity(detailTiles);
            }
            if (detail != null && wantedDetail >= 0) {
                detail.load(wantedDetail);
            } else if (detailFrames != null && !precisionZoom.isZoomed()) {
                detailFrames.release();
            }
            canvas.drawRect(clipLeft, top, startX, dp(46), dimPaint);
            canvas.drawRect(endX, top, clipRight, end, dimPaint);
            canvas.restore();
        }

        if (!isLivePhoto) {
            canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), 0xFF, Canvas.ALL_SAVE_FLAG);
            rect3.set(startX - dpf2(10), top, endX + dpf2(10), end);
            whitePaint.setAlpha(0xFF);
            canvas.drawRoundRect(rect3, dpf2(6), dpf2(6), whitePaint);
            rect3.set(startX, top + dpf2(2), endX, end - dpf2(2));
            canvas.drawRect(rect3, cutPaint);
            canvas.restore();

            final float hw = dp(2), hh = dp(10);
            float hx = startX - (dpf2(10) - hw) / 2f, hy = top + (end - top - hh) / 2f;
            rect3.set(hx, hy, hx - hw, hy + hh);
            canvas.drawRoundRect(rect3, dpf2(6), dpf2(6), handlePaint);

            hx = endX + (dpf2(10) - hw) / 2f;
            rect3.set(hx, hy, hx + hw, hy + hh);
            canvas.drawRoundRect(rect3, dpf2(6), dpf2(6), handlePaint);
        }

        float loopT = loopProgress.set(0);
        if (loopT > 0) {
            drawProgress(canvas, progressRight, loopT, whitePaint);
        }
        drawProgress(canvas, playProgress, 1f - loopT, whitePaint);

        if (isLivePhoto) {
            drawProgress(canvas, progressPreview, 1f, yellowPaint);
        }
    }

    private void drawProgress(Canvas canvas, float progress, float scale, Paint paint) {
        float top = dp(2);
        float end = top + dp(4 + 38 + 4);

        float h = end - top;
        top += h / 2f * (1f - scale);
        end -= h / 2f * (1f - scale);
        shadowPaint.setAlpha((int) (0x26 * scale));
        paint.setAlpha((int) (0xff * scale));

        float cx = progressToX(progress);
        rect3.set(cx - dpf2(1.5f), top, cx + dpf2(1.5f), end);
        rect3.inset(-dpf2(0.66f), -dpf2(0.66f));
        canvas.drawRoundRect(rect3, dp(6), dp(6), shadowPaint);
        rect3.set(cx - dpf2(1.5f), top, cx + dpf2(1.5f), end);
        canvas.drawRoundRect(rect3, dp(6), dp(6), paint);
    }

    private static class BitmapFrame {
        Bitmap bitmap;
        float alpha;

        public BitmapFrame(Bitmap bitmap) {
            this.bitmap = bitmap;
        }
    }

    public void invalidateBlur() {
        if (customBlur() && hasBlur) {
            invalidate();
        }
    }

    protected boolean customBlur() {
        return false;
    }

    protected void drawBlur(Canvas canvas, RectF rect) {

    }
}
