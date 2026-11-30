package org.telegram.ui.Cells.Messages;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;
import android.text.TextPaint;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.Theme;

/** An offer to buy a gift or to change the chat's sharing: {@link ChatItemType#ACTION_OFFER}. */
public class ChatOfferActionCell extends ChatButtonCardActionCell {

    public ChatOfferActionCell(Context context, boolean canDrawInParent, @Nullable Theme.ResourcesProvider resourcesProvider) {
        super(context, canDrawInParent, resourcesProvider);
    }

    @NonNull
    @Override
    public ChatItemType getItemType() {
        return ChatItemType.ACTION_OFFER;
    }

    @NonNull
    @Override
    ButtonCardActionLayout createButtonCard() {
        return new OfferCardActionLayout(this, getCurrentAccount(), getResourcesProvider());
    }

    @NonNull
    @Override
    protected TextPaint getTextLayoutPaint() {
        final MessageObject messageObject = getMessageObject();
        if (showsOwnKind() && messageObject != null && (messageObject.type == MessageObject.TYPE_GIFT_OFFER_REJECTED || messageObject.type == MessageObject.TYPE_SHARING_OFFER)) {
            return (TextPaint) getThemedPaint(Theme.key_paint_chatActionText3);
        }
        return super.getTextLayoutPaint();
    }
    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (!(card instanceof OfferCardActionLayout)) return;
        final OfferCardActionLayout layout = (OfferCardActionLayout) card;
        if (!layout.hasOnchainOfferForAccessibility()) return;
        final CharSequence details = layout.getOnchainAccessibilityDetails();
        if (!TextUtils.isEmpty(details)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                final CharSequence base = info.getContentDescription();
                info.setContentDescription(TextUtils.isEmpty(base) ? details : TextUtils.concat(base, "\n", details));
            } else {
                final CharSequence base = info.getText();
                info.setText(TextUtils.isEmpty(base) ? details : TextUtils.concat(base, "\n", details));
            }
        }
        final boolean available = layout.canClickOnchainForAccessibility();
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        info.setClickable(available);
        if (layout.isOnchainBusyForAccessibility()) {
            androidx.core.view.accessibility.AccessibilityNodeInfoCompat.wrap(info).setStateDescription(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.Loading));
        }
        if (available) {
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                AccessibilityNodeInfo.ACTION_CLICK, layout.getOnchainAccessibilityButtonLabel()));
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (action == AccessibilityNodeInfo.ACTION_CLICK && card instanceof OfferCardActionLayout) {
            final OfferCardActionLayout layout = (OfferCardActionLayout) card;
            if (layout.hasOnchainOfferForAccessibility()) {
                return layout.performOnchainAccessibilityClick();
            }
        }
        return super.performAccessibilityAction(action, arguments);
    }
}
