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
import org.telegram.ui.Components.SuggestBirthdayActionLayout;

/** A suggested date of birth: {@link ChatItemType#ACTION_BIRTHDAY}. */
public class ChatBirthdayActionCell extends ChatCardActionCell {

    @Nullable
    private SuggestBirthdayActionLayout birthdayLayout;

    public ChatBirthdayActionCell(Context context, boolean canDrawInParent, @Nullable Theme.ResourcesProvider resourcesProvider) {
        super(context, canDrawInParent, resourcesProvider);
    }

    @NonNull
    @Override
    public ChatItemType getItemType() {
        return ChatItemType.ACTION_BIRTHDAY;
    }

    @NonNull
    @Override
    ActionCardLayout bindCardLayout(@NonNull MessageObject messageObject, boolean messageIdChanged) {
        if (birthdayLayout == null) {
            birthdayLayout = new SuggestBirthdayActionLayout(getCurrentAccount(), this, getResourcesProvider());
        }
        birthdayLayout.set(messageObject);
        return birthdayLayout;
    }
    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (card == null || card != birthdayLayout) return;
        final CharSequence details = birthdayLayout.getAccessibilityDetails();
        if (!TextUtils.isEmpty(details)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                final CharSequence base = info.getContentDescription();
                info.setContentDescription(TextUtils.isEmpty(base) ? details : TextUtils.concat(base, "\n", details));
            } else {
                final CharSequence base = info.getText();
                info.setText(TextUtils.isEmpty(base) ? details : TextUtils.concat(base, "\n", details));
            }
        }
        final CharSequence button = birthdayLayout.getAccessibilityButtonLabel();
        if (!TextUtils.isEmpty(button)) {
            info.setClickable(true);
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, button));
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (action == AccessibilityNodeInfo.ACTION_CLICK && card != null && card == birthdayLayout &&
            !TextUtils.isEmpty(birthdayLayout.getAccessibilityButtonLabel())) {
            birthdayLayout.open();
            return true;
        }
        return super.performAccessibilityAction(action, arguments);
    }
}
