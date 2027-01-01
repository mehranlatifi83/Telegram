package org.telegram.ui.bots;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.RadioButton;
import android.widget.Button;
import androidx.recyclerview.widget.RecyclerView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

public class AgentProviderCell extends FrameLayout {

    private final Theme.ResourcesProvider resourcesProvider;

    private final BackupImageView imageView;
    private final AvatarDrawable avatarDrawable = new AvatarDrawable();
    private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable emojiDrawable;
    private final TextView titleView;
    private final TextView subtitleView;
    private final ImageView checkView;
    private final ImageView arrowView;

    private boolean needDivider;
    private boolean checkable, checked;

    public AgentProviderCell(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setFocusable(true);

        imageView = new BackupImageView(context);
        imageView.setRoundRadius(dp(8));
        imageView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        avatarDrawable.setRoundRadius(dp(8));
        addView(imageView, LayoutHelper.createFrame(28, 28, Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT), 15, 0, 15, 0));

        emojiDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(imageView, dp(28), AnimatedEmojiDrawable.CACHE_TYPE_EMOJI_STATUS);
        emojiDrawable.setCurrentAccount(currentAccount);

        LinearLayout textLayout = new LinearLayout(context);
        textLayout.setOrientation(LinearLayout.VERTICAL);

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        titleView.setSingleLine();
        titleView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        textLayout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        subtitleView = new TextView(context);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        subtitleView.setSingleLine();
        subtitleView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        subtitleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        textLayout.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        addView(textLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL, LocaleController.isRTL ? 56 : 61, 0, LocaleController.isRTL ? 61 : 56, 0));

        checkView = new ImageView(context);
        checkView.setScaleType(ImageView.ScaleType.CENTER);
        checkView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        checkView.setImageResource(R.drawable.checkbig);
        checkView.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_featuredStickers_addedIcon, resourcesProvider), PorterDuff.Mode.SRC_IN));
        addView(checkView, LayoutHelper.createFrame(24, 24, Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT), 18, 0, 18, 0));

        arrowView = new ImageView(context);
        arrowView.setScaleType(ImageView.ScaleType.CENTER);
        arrowView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        arrowView.setImageResource(R.drawable.msg_arrowright);
        arrowView.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider), PorterDuff.Mode.SRC_IN));
        if (LocaleController.isRTL) {
            arrowView.setScaleX(-1);
        }
        addView(arrowView, LayoutHelper.createFrame(24, 24, Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT), 14, 0, 14, 0));

        setWillNotDraw(false);
    }

    public void set(TLGen_agent_Provider provider, String fallbackId, boolean showVendor, boolean checked, boolean arrow, boolean divider) {
        this.checked = checked;
        this.checkable = showVendor || checked;
        final String title = provider != null ? provider.title : fallbackId;
        titleView.setText(title);
        if (provider == null) {
            subtitleView.setText("");
        } else if (!showVendor && provider.models_searchable) {
            subtitleView.setText(getString(R.string.AgentHundredsOfModels));
        } else {
            subtitleView.setText(provider.vendor);
        }
        if (provider != null && provider.icon_emoji_id != 0) {
            emojiDrawable.set(provider.icon_emoji_id, false);
            imageView.setImageDrawable(emojiDrawable);
        } else {
            emojiDrawable.set((org.telegram.tgnet.TLRPC.Document) null, false);
            avatarDrawable.setInfo(title == null ? 0 : title.hashCode(), title, null);
            imageView.setImageDrawable(avatarDrawable);
        }
        checkView.setVisibility(checked ? View.VISIBLE : View.GONE);
        arrowView.setVisibility(arrow ? View.VISIBLE : View.GONE);
        needDivider = divider;
        invalidate();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setText(TextUtils.isEmpty(subtitleView.getText()) ? titleView.getText() : TextUtils.concat(titleView.getText(), ", ", subtitleView.getText()));
        if (checkable) {
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(checked);
        } else if (isEnabled()) {
            info.setClassName(Button.class.getName());
        }
        info.setClickable(isEnabled());
        if (isEnabled()) info.addAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle args) {
        if (action == AccessibilityNodeInfo.ACTION_CLICK && isEnabled() && getParent() instanceof RecyclerListView) {
            final RecyclerListView list = (RecyclerListView) getParent();
            final int position = list.getChildAdapterPosition(this);
            if (position == RecyclerView.NO_POSITION) return false;
            list.clickItem(this, position);
            return true;
        }
        return super.performAccessibilityAction(action, args);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if ((keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_DPAD_CENTER) && performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null)) return true;
        return super.onKeyUp(keyCode, event);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        emojiDrawable.attach();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        emojiDrawable.detach();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(60) + (needDivider ? 1 : 0), MeasureSpec.EXACTLY)
        );
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (needDivider) {
            canvas.drawLine(LocaleController.isRTL ? 0 : dp(61), getMeasuredHeight() - 1, getMeasuredWidth() - (LocaleController.isRTL ? dp(61) : 0), getMeasuredHeight() - 1, Theme.getThemePaint(Theme.key_paint_divider, resourcesProvider));
        }
    }

    public static class Factory extends UItem.UItemFactory<AgentProviderCell> {
        static { setup(new Factory()); }

        @Override
        public AgentProviderCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new AgentProviderCell(context, currentAccount, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((AgentProviderCell) view).set((TLGen_agent_Provider) item.object, null, false, item.checked, item.intValue == 1, divider);
        }

        public static UItem of(int id, TLGen_agent_Provider provider, boolean arrow) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.id = id;
            item.object = provider;
            item.intValue = arrow ? 1 : 0;
            return item;
        }
    }
}
