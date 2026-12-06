package com.shuttle.mobile.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.shuttle.mobile.R;

import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.Objects;

final class Dashboard {
    private final View root;
    private final TextView notice;
    private final View retry;
    private FleetApi.Call request;

    private Dashboard(View root) {
        this.root = root;
        notice = root.findViewById(R.id.tvDashboardLoadState);
        retry = root.findViewById(R.id.btnDashboardRetry);
        retry.setOnClickListener(v -> load());
    }

    static View create(Context context, ViewGroup parent) {
        View root = LayoutInflater.from(context).inflate(R.layout.activity_operator_dashboard, parent, false);
        root.setTag(new Dashboard(root));
        String name = Session.getName();
        if (name != null && !name.trim().isEmpty()) {
            TextView greeting = root.findViewById(R.id.tvDashboardGreeting);
            greeting.setText(context.getString(R.string.welcome_name, name.trim().split("\\s+")[0]));
        }
        return root;
    }

    static void refresh(View root) {
        if (root != null) ((Dashboard) root.getTag()).load();
    }

    static void pause(View root) {
        if (root == null) return;
        Dashboard dashboard = (Dashboard) root.getTag();
        if (dashboard.request != null) dashboard.request.cancel();
        dashboard.request = null;
    }

    private void load() {
        text(R.id.tvDashboardDate, DateFormat.getDateInstance(DateFormat.FULL).format(new Date()));
        String token = Session.getToken();
        if (request != null || token == null) return;
        request = FleetApi.poll("/dashboard", new FleetApi.Callback() {
            @Override public void onSuccess(JSONObject result) {
                request = null;
                if (!Objects.equals(token, Session.getToken())) return;
                render(result);
                boolean missing = !result.has("totalUnits");
                notice.setText(R.string.dashboard_error);
                notice.setVisibility(missing ? View.VISIBLE : View.GONE);
                retry.setVisibility(missing ? View.VISIBLE : View.GONE);
            }

            @Override public void onError(int status, String message) {
                request = null;
                if (!Objects.equals(token, Session.getToken())) return;
                render(new JSONObject());
                notice.setText(R.string.dashboard_error);
                notice.setVisibility(View.VISIBLE);
                retry.setVisibility(View.VISIBLE);
            }
        });
    }

    private void render(JSONObject row) {
        int total = row.optInt("totalUnits", -1);
        int active = row.optInt("activeUnits", -1);
        int available = row.optInt("inactiveUnits", -1);
        text(R.id.tvDashboardActiveShifts, number(row.optInt("activeShifts", -1)));
        text(R.id.tvDashboardDriversOnDuty, number(row.optInt("driversActive", -1)));
        text(R.id.tvDashboardTotalUnits, total < 0 ? "—" :
                root.getResources().getQuantityString(R.plurals.dashboard_units_total, total, total));
        text(R.id.tvDashboardInService, number(active));
        text(R.id.tvDashboardAvailable, number(available));
        weight(R.id.barDashboardInService, Math.max(0, active));
        weight(R.id.barDashboardAvailable, Math.max(0, available));
    }

    private static String number(int value) {
        return value < 0 ? "—" : String.valueOf(value);
    }

    private void text(int id, String value) {
        TextView label = root.findViewById(id);
        if (!value.contentEquals(label.getText())) label.setText(value);
    }

    private void weight(int id, int value) {
        View bar = root.findViewById(id);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) bar.getLayoutParams();
        if (params.weight != value) {
            params.weight = value;
            bar.setLayoutParams(params);
        }
    }
}
