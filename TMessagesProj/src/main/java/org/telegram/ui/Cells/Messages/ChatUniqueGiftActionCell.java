package org.telegram.ui.Cells.Messages;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Stars.StarGiftUniqueActionLayout;

/** A unique gift: {@link ChatItemType#ACTION_UNIQUE_GIFT}. */
public class ChatUniqueGiftActionCell extends ChatCardActionCell {

    /** Made on the cell's first message; the story repost reads its gift image. */
    @Nullable
    public StarGiftUniqueActionLayout starGiftLayout;

    public ChatUniqueGiftActionCell(Context context, boolean canDrawInParent, @Nullable Theme.ResourcesProvider resourcesProvider) {
        super(context, canDrawInParent, resourcesProvider);
    }

    @NonNull
    @Override
    public ChatItemType getItemType() {
        return ChatItemType.ACTION_UNIQUE_GIFT;
    }

    @NonNull
    @Override
    ActionCardLayout bindCardLayout(@NonNull MessageObject messageObject, boolean messageIdChanged) {
        if (starGiftLayout == null) {
            starGiftLayout = new StarGiftUniqueActionLayout(getCurrentAccount(), this, getResourcesProvider());
        }
        starGiftLayout.set(messageObject, !messageIdChanged);
        return starGiftLayout;
    }

    @Override
    protected void bindCard(@NonNull MessageObject messageObject, boolean ownKind, boolean messageIdChanged) {
        if (!ownKind && starGiftLayout != null) {
            starGiftLayout.set(null, false);
        }
        super.bindCard(messageObject, ownKind, messageIdChanged);
    }

    public boolean hasStarGiftLayout() {
        return card != null && starGiftLayout != null && starGiftLayout.has();
    }
    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (!hasStarGiftLayout()) return;
        final CharSequence details = starGiftLayout.getAccessibilityDetails();
        if (!TextUtils.isEmpty(details)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                final CharSequence base = info.getContentDescription();
                info.setContentDescription(TextUtils.isEmpty(base) ? details : TextUtils.concat(base, "\n", details));
            } else {
                final CharSequence base = info.getText();
                info.setText(TextUtils.isEmpty(base) ? details : TextUtils.concat(base, "\n", details));
            }
        }
        info.setClickable(true);
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, starGiftLayout.getAccessibilityButtonLabel()));
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (action == AccessibilityNodeInfo.ACTION_CLICK && hasStarGiftLayout()) {
            starGiftLayout.performAccessibilityClick();
            return true;
        }
        return super.performAccessibilityAction(action, arguments);
    }
}
