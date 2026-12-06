package com.shuttle.mobile.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.shuttle.mobile.R;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Terminal-scoped vehicle list using the existing shuttle endpoints. */
public final class Fleet {
    private final Context context;
    private final List<JSONObject> units = new ArrayList<>();
    private View root;
    private LinearLayout list;
    private View empty;
    private TextView emptyTitle, emptyDescription;
    private final TextView[] chips = new TextView[3];
    private final List<JSONObject> workers = new ArrayList<>();
    private boolean assignmentsLoaded;
    private boolean assignmentsLoading;
    private UnitDetails openDetails;
    private String query = "";
    private int filter;
    private boolean loading;
    private String failure;

    private Fleet(Context context) { this.context = context; }

    public static View create(Context context, ViewGroup parent) {
        Fleet page = new Fleet(context);
        page.root = LayoutInflater.from(context).inflate(R.layout.activity_operator_fleet, parent, false);
        page.root.setTag(page);
        page.list = page.root.findViewById(R.id.fleetList);
        page.empty = page.root.findViewById(R.id.fleetEmptyState);
        page.emptyTitle = page.empty.findViewById(R.id.tvEmptyTitle);
        page.emptyDescription = page.empty.findViewById(R.id.tvEmptyDescription);
        ((ImageView) page.empty.findViewById(R.id.ivEmptyState)).setImageResource(R.drawable.ic_vehicle);
        page.chips[0] = page.root.findViewById(R.id.chipAll);
        page.chips[1] = page.root.findViewById(R.id.chipOn);
        page.chips[2] = page.root.findViewById(R.id.chipOff);
        for (int i = 0; i < page.chips.length; i++) {
            final int index = i;
            page.chips[i].setOnClickListener(v -> { page.filter = index; page.render(); });
        }
        ((EditText) page.root.findViewById(R.id.etFleetSearch)).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { page.query = text.toString(); page.render(); }
        });
        page.root.findViewById(R.id.btnFleetAddUnit).setOnClickListener(v -> page.addUnit());

        page.load();
        return page.root;
    }

    public static void refresh(View root) {
        if (root != null && root.getTag() instanceof Fleet) ((Fleet) root.getTag()).load();
    }

    private boolean active() {
        return Session.isSignedIn() && (!(context instanceof Activity)
                || (!((Activity) context).isFinishing() && !((Activity) context).isDestroyed()));
    }

    private void load() {
        if (loading) return;
        loading = true;
        failure = null;
        render();
        String token = Session.getToken();
        FleetApi.get("/shuttles", new FleetApi.Callback() {
            @Override public void onSuccess(JSONObject result) {
                if (!active() || !java.util.Objects.equals(token, Session.getToken())) return;
                loading = false;
                JSONArray rows = result.optJSONArray("shuttles");
                if (rows == null) { failure = "Unexpected fleet reply. Tap to retry."; render(); return; }
                units.clear();
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row != null) units.add(row);
                }
                render();
                refreshDetails();
                loadAssignments();
            }
            @Override public void onError(int status, String message) {
                if (!active() || !java.util.Objects.equals(token, Session.getToken())) return;
                loading = false;
                failure = message + " · Tap to retry";
                render();
            }
        });
    }

    private void render() {
        list.removeAllViews();
        String q = query.trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (JSONObject unit : units) {
            String status = unit.optString("status");
            if (filter == 1 && !"IN_SERVICE".equals(status)) continue;
            if (filter == 2 && !"AVAILABLE".equals(status)) continue;
            String searchable = unit.optString("shuttleId") + " " + unit.optString("plateNumber")
                    + " " + assignedName(unit);
            if (!searchable.toLowerCase(Locale.ROOT).contains(q)) continue;
            View card = LayoutInflater.from(context).inflate(R.layout.item_fleet_unit, list, false);
            ((TextView) card.findViewById(R.id.tvUnitName)).setText(shuttleTitle(unit));
            ((TextView) card.findViewById(R.id.tvUnitPlate)).setText(
                    unit.optString("plateNumber"));
            ((TextView) card.findViewById(R.id.tvUnitDriver)).setText(
                    assignedName(unit));
            TextView badge = card.findViewById(R.id.tvUnitStatus);
            badge.setText(statusLabel(status));
            badge.setTextColor(ContextCompat.getColor(context,
                    "IN_SERVICE".equals(status) ? R.color.success : R.color.primary));
            card.setOnClickListener(v -> details(unit));
            list.addView(card);
            shown++;
        }
        empty.setVisibility(shown == 0 || failure != null ? View.VISIBLE : View.GONE);
        if (failure != null) {
            emptyTitle.setText("Could not load fleet units");
            emptyDescription.setText(failure);
            empty.setOnClickListener(v -> load());
        } else {
            empty.setOnClickListener(null);
            empty.setClickable(false);
            emptyTitle.setText(loading ? "Loading fleet…"
                    : units.isEmpty() ? "No shuttle units yet" : "No matching shuttle units");
            emptyDescription.setText(loading ? "" : units.isEmpty()
                    ? "Add a shuttle unit to get started." : "Try a different search or filter.");
        }
        emptyDescription.setVisibility(emptyDescription.length() == 0 ? View.GONE : View.VISIBLE);
        chips[0].setText("All (" + units.size() + ")");
        chips[1].setText("In Service (" + statusCount("IN_SERVICE") + ")");
        chips[2].setText("Available (" + statusCount("AVAILABLE") + ")");
        for (int i = 0; i < chips.length; i++) {
            chips[i].setBackgroundResource(filter == i ? R.drawable.tab_selected : R.drawable.tab_unselected);
            chips[i].setTextColor(ContextCompat.getColor(context,
                    filter == i ? R.color.white : R.color.text_secondary));
        }
    }

    private int statusCount(String status) {
        int total = 0;
        for (JSONObject unit : units) if (status.equals(unit.optString("status"))) total++;
        return total;
    }

    private void loadAssignments() {
        if (assignmentsLoading) return;
        assignmentsLoading = true;
        String token = Session.getToken();
        FleetApi.get("/workers", new FleetApi.Callback() {
            @Override public void onSuccess(JSONObject reply) {
                if (!active() || !java.util.Objects.equals(token, Session.getToken())) return;
                assignmentsLoading = false;
                JSONArray rows = reply.optJSONArray("workers");
                if (rows == null) return;
                workers.clear();
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row != null) workers.add(row);
                }
                assignmentsLoaded = true;
                render();
                refreshDetails();
            }
            @Override public void onError(int status, String message) {
                // A failed assignment lookup must not erase the fleet or invent an unassigned state.
                assignmentsLoading = false;
            }
        });
    }

    private List<JSONObject> assignedWorkers(JSONObject unit) {
        List<JSONObject> assigned = new ArrayList<>();
        String id = unit.optString("shuttleId");
        for (JSONObject worker : workers) {
            if (!"DRIVER".equals(FleetApi.text(worker, "role"))) continue;
            // The CSV list has a shared column layout. A driver's value1 is always its assigned unit.
            String assignedId = value(worker, "shuttleId", FleetApi.text(worker, "value1"));
            if (id.equals(assignedId)) assigned.add(worker);
        }
        return assigned;
    }

    private String assignedName(JSONObject unit) {
        String activeDriver = FleetApi.text(unit, "driverName");
        if (!activeDriver.isEmpty()) return activeDriver;
        List<String> names = new ArrayList<>();
        for (JSONObject worker : assignedWorkers(unit)) {
            String name = FleetApi.text(worker, "fullName");
            if (!name.isEmpty()) names.add(name);
        }
        if (!names.isEmpty()) return android.text.TextUtils.join(", ", names);
        return assignmentsLoaded ? "No driver assigned" : "Assignment unavailable";
    }

    private static String shuttleTitle(JSONObject unit) {
        String id = unit.optString("shuttleId");
        return id.startsWith("#") ? "Shuttle " + id : "Shuttle #" + id;
    }

    private void shuttleIcon(LinearLayout parent) {
        ImageView icon = new ImageView(context);
        icon.setImageResource(R.drawable.ic_vehicle);
        icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary)));
        icon.setBackgroundResource(R.drawable.icon_square_bg);
        icon.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(60), dp(60));
        size.gravity = Gravity.CENTER_HORIZONTAL;
        size.bottomMargin = dp(12);
        parent.addView(icon, size);
    }

    private void details(JSONObject unit) {
        openDetails = new UnitDetails(unit);
    }

    private void refreshDetails() {
        if (openDetails == null) return;
        for (JSONObject unit : units) {
            if (openDetails.id.equals(unit.optString("shuttleId"))) {
                openDetails.bind(unit);
                return;
            }
        }
        openDetails.page.dismiss();
    }

    private final class UnitDetails {
        final String id;
        final android.app.Dialog page;
        final TextView badge, locationState, locationAction;
        final LinearLayout assignment;

        UnitDetails(JSONObject unit) {
            id = unit.optString("shuttleId");
            LinearLayout content = WorkerDialogs.detailContent(context);
            LinearLayout identity = WorkerDialogs.detailSection(context, content, "");
            identity.setPadding(dp(16), dp(20), dp(16), dp(16));
            shuttleIcon(identity);
            TextView name = WorkerDialogs.detailText(context, shuttleTitle(unit), 20, true);
            name.setGravity(Gravity.CENTER);
            identity.addView(name);
            String plateNumber = value(unit, "plateNumber", "Not recorded");
            TextView plate = WorkerDialogs.detailText(context, plateNumber, 13, false);
            plate.setGravity(Gravity.CENTER);
            identity.addView(plate);

            badge = WorkerDialogs.detailText(context, "", 12, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackgroundResource(R.drawable.chip_bg);
            badge.setPadding(dp(12), dp(5), dp(12), dp(5));
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
            badgeParams.gravity = Gravity.CENTER_HORIZONTAL;
            badgeParams.topMargin = dp(8);
            identity.addView(badge, badgeParams);

            LinearLayout information = WorkerDialogs.detailSection(context, content, "Vehicle Information");
            WorkerDialogs.informationRow(context, information, "Unit Number", id);
            WorkerDialogs.informationRow(context, information, "Plate Number", plateNumber);
            WorkerDialogs.informationRow(context, information, "Vehicle Model", value(unit, "vehicleModel", "Not recorded"));
            LinearLayout location = WorkerDialogs.detailSection(context, content, context.getString(R.string.shuttle_live_location));
            locationState = WorkerDialogs.detailText(context, "", 13, false);
            locationState.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
            locationState.setPadding(0, dp(8), 0, dp(8));
            locationState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            location.addView(locationState);
            locationAction = WorkerDialogs.detailText(context, context.getString(R.string.shuttle_view_location), 13, true);
            locationAction.setId(R.id.btnViewShuttleLocation);
            locationAction.setMinHeight(dp(48));
            locationAction.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            locationAction.setTextColor(ContextCompat.getColor(context, R.color.primary));
            location.addView(locationAction, new LinearLayout.LayoutParams(-1, -2));
            assignment = WorkerDialogs.detailSection(context, content, "Assigned Driver");

            page = WorkerDialogs.showDetailPage(context, "Shuttle Details", content);
            page.setOnDismissListener(dialog -> {
                if (openDetails == this) openDetails = null;
            });
            bind(unit);
        }

        void bind(JSONObject unit) {
            String status = unit.optString("status");
            boolean inService = "IN_SERVICE".equals(status);
            badge.setText(statusLabel(status));
            badge.setTextColor(ContextCompat.getColor(context, inService ? R.color.success : R.color.primary));

            String shiftId = FleetApi.text(unit, "shiftId");
            locationAction.setVisibility(inService ? View.VISIBLE : View.GONE);
            locationAction.setOnClickListener(inService
                    ? v -> ShuttleLocationActivity.open(context, id, shiftId) : null);
            boolean locationReady = inService && unit.optLong("positionTtlMillis", 0) > 0;
            locationState.setVisibility(locationReady ? View.GONE : View.VISIBLE);
            locationState.setText("AVAILABLE".equals(status) ? R.string.shuttle_no_location : R.string.shuttle_location_unavailable);
            renderAssignment(assignment, unit);
        }
    }

    private void renderAssignment(LinearLayout assignment, JSONObject unit) {
        assignment.removeAllViews();
        List<JSONObject> assigned = assignedWorkers(unit);
        String activeName = FleetApi.text(unit, "driverName");
        String activeId = FleetApi.text(unit, "driverId");
        long activeStart = unit.optLong("shiftStartTime", 0);

        if (!activeName.isEmpty() && assigned.stream().noneMatch(w -> activeId.equals(w.optString("employeeId")))) {
            addDriver(assignment, activeName, "On Duty", activeStart);
        }
        if (assigned.isEmpty() && activeName.isEmpty()) {
            if (assignmentsLoaded) {
                ImageView icon = new ImageView(context);
                icon.setImageResource(R.drawable.ic_person);
                icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary)));
                icon.setBackgroundResource(R.drawable.empty_icon_bg);
                icon.setPadding(dp(12), dp(12), dp(12), dp(12));
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(48), dp(48));
                size.gravity = Gravity.CENTER_HORIZONTAL;
                size.topMargin = dp(8);
                assignment.addView(icon, size);
            }
            TextView state = WorkerDialogs.detailText(context, assignedName(unit), 13, true);
            state.setGravity(Gravity.CENTER);
            state.setPadding(0, dp(10), 0, dp(12));
            assignment.addView(state);
        }
        for (JSONObject worker : assigned) {
            boolean driving = activeId.equals(worker.optString("employeeId"));
            String duty = switch (FleetApi.text(worker, "shiftStatus")) {
                case "ON_BREAK" -> "On Break";
                case "ON_SHIFT" -> "On Duty";
                case "OFF_SHIFT" -> driving ? "On Duty" : "Off Duty";
                default -> driving ? "On Duty" : "Unavailable";
            };
            addDriver(assignment, worker.optString("fullName"), duty, driving ? activeStart : 0);
        }
    }

    private void addDriver(LinearLayout assignment, String name, String duty, long start) {
        WorkerDialogs.informationRow(context, assignment, "Driver", name);
        WorkerDialogs.informationRow(context, assignment, "Duty status", duty);
        if (start > 0) {
            WorkerDialogs.informationRow(context, assignment, "Shift start",
                    com.shuttle.common.ShiftTime.timestamp(start, "EEE, MMM d · h:mm a"));
        }
    }

    private void addUnit() {
        LinearLayout form = WorkerDialogs.detailContent(context);
        shuttleIcon(form);
        AddFleetUnitForm.show(form, this::active, () -> {
            com.google.android.material.snackbar.Snackbar.make(root, "Fleet unit added successfully.", 4000).show();
            load();
        });
    }

    private static String value(JSONObject row, String key, String fallback) {
        String text = FleetApi.text(row, key);
        return text.isEmpty() ? fallback : text;
    }
    private String statusLabel(String code) {
        return context.getString(switch (code) {
            case "IN_SERVICE" -> R.string.in_service_label;
            case "AVAILABLE" -> R.string.available_label;
            default -> R.string.shuttle_status_unavailable;
        });
    }
    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
}
