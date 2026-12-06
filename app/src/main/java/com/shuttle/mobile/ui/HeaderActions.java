package com.shuttle.mobile.ui;

import android.view.View;

/** Keeps the tapped header action selected until its dashboard resumes. */
final class HeaderActions {
    private View selected;

    HeaderActions(View notification, Runnable openNotifications, View profile, Runnable openProfile) {
        notification.setOnClickListener(v -> selectAndOpen(v, openNotifications));
        profile.setOnClickListener(v -> selectAndOpen(v, openProfile));
    }

    private void selectAndOpen(View action, Runnable open) {
        clearSelection();
        selected = action;
        selected.setSelected(true);
        open.run();
    }

    void clearSelection() {
        if (selected == null) return;
        selected.setSelected(false);
        selected = null;
    }
}
