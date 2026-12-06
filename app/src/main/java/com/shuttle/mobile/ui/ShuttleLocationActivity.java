package com.shuttle.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.shuttle.common.Role;
import com.shuttle.common.ShiftTime;
import com.shuttle.common.ValidationUtil;
import com.shuttle.mobile.R;

import org.json.JSONObject;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.overlay.Marker;

import java.util.Objects;

public final class ShuttleLocationActivity extends AppCompatActivity {
    private static final String UNIT = "shuttleId";
    private static final String SHIFT = "shiftId";
    private static final long POLL_INTERVAL_MS = 3_000L;

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::load;
    private final Runnable expire = () -> clearLocation(R.string.shuttle_location_unavailable);
    private String token, unitId, shiftId;
    private boolean foreground, ended;
    private FleetApi.Call request;
    private TextView state, updated;
    private FrameLayout mapHost;
    private LocationMap map;

    static void open(Context context, String unit, String shift) {
        context.startActivity(new Intent(context, ShuttleLocationActivity.class)
                .putExtra(UNIT, unit).putExtra(SHIFT, shift));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        token = Session.getToken();
        unitId = getIntent().getStringExtra(UNIT);
        shiftId = getIntent().getStringExtra(SHIFT);
        if (token == null || Session.getRole() != Role.OPERATOR || unitId == null || unitId.isEmpty()) {
            finish();
            return;
        }
        if (saved != null) ended = saved.getBoolean("ended");
        setContentView(R.layout.view_detail_page);
        ((TextView) findViewById(R.id.tvDetailTitle)).setText(R.string.shuttle_live_location);
        findViewById(R.id.btnDetailBack).setOnClickListener(v -> finish());
        FrameLayout content = findViewById(R.id.detailPageContent);
        View card = getLayoutInflater().inflate(R.layout.view_shuttle_location, content, false);
        content.addView(card);
        ((TextView) card.findViewById(R.id.tvLiveShuttleUnit)).setText(getString(R.string.shuttle_live_unit, unitId));
        state = card.findViewById(R.id.tvShuttleLocationState);
        updated = card.findViewById(R.id.tvShuttleLocationUpdated);
        mapHost = card.findViewById(R.id.shuttleLocationMapHost);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("ended", ended);
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        foreground = true;
        if (ended) clearLocation(R.string.shuttle_location_shift_ended);
        else if (shiftId == null || shiftId.isEmpty()) clearLocation(R.string.shuttle_location_unavailable);
        else load();
    }

    @Override protected void onPause() {
        foreground = false;
        clock.removeCallbacks(refresh);
        if (request != null) request.cancel();
        request = null;
        if (state != null && !ended) clearLocation(R.string.shuttle_location_loading);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (map != null) map.destroy();
        super.onDestroy();
    }

    private void load() {
        if (!foreground || ended || request != null || !Objects.equals(token, Session.getToken())) return;
        long started = SystemClock.elapsedRealtime();
        request = FleetApi.poll("/shuttles/" + FleetApi.encode(unitId), new FleetApi.Callback() {
            @Override public void onSuccess(JSONObject row) {
                request = null;
                if (!foreground || !Objects.equals(token, Session.getToken())) return;
                render(row, started);
                if (!ended) clock.postDelayed(refresh, POLL_INTERVAL_MS);
            }

            @Override public void onError(int code, String message) {
                request = null;
                if (!foreground || !Objects.equals(token, Session.getToken())) return;
                clearLocation(R.string.shuttle_location_unavailable);
                if (code != 401 && code != 403 && code != 404) clock.postDelayed(refresh, POLL_INTERVAL_MS);
            }
        });
    }

    private void render(JSONObject row, long started) {
        if (!unitId.equals(row.optString(UNIT))) {
            clearLocation(R.string.shuttle_location_unavailable);
            return;
        }
        String status = row.optString("status");
        String currentShift = FleetApi.text(row, SHIFT);
        if ("AVAILABLE".equals(status) || (!currentShift.isEmpty() && !shiftId.equals(currentShift))) {
            ended = true;
            clearLocation(R.string.shuttle_location_shift_ended);
            return;
        }
        long measured = row.optLong("positionTime", 0);
        long remaining = row.optLong("positionTtlMillis", 0) - (SystemClock.elapsedRealtime() - started);
        double latitude = row.optDouble("latitude", Double.NaN);
        double longitude = row.optDouble("longitude", Double.NaN);
        if (!"IN_SERVICE".equals(status) || !shiftId.equals(currentShift) || measured <= 0
                || remaining <= 0 || !ValidationUtil.isTrackingFix(latitude, longitude)) {
            clearLocation(R.string.shuttle_location_unavailable);
            return;
        }
        if (map == null) {
            map = new LocationMap(this);
            mapHost.addView(map, new FrameLayout.LayoutParams(-1, -1));
        }
        mapHost.setVisibility(View.VISIBLE);
        map.resume();
        map.showFix(new GeoPoint(latitude, longitude));
        updated.setText(getString(R.string.shuttle_location_updated,
                ShiftTime.timestamp(measured, "MMM d, h:mm:ss a 'PHT'")));
        updated.setVisibility(View.VISIBLE);
        state.setVisibility(View.GONE);
        clock.removeCallbacks(expire);
        clock.postDelayed(expire, remaining);
    }

    private void clearLocation(int message) {
        clock.removeCallbacks(expire);
        if (map != null) map.clearFix();
        mapHost.setVisibility(View.GONE);
        updated.setVisibility(View.GONE);
        state.setText(message);
        state.setVisibility(View.VISIBLE);
    }

    private static final class LocationMap extends StreetMapCard {
        private final Marker marker;
        private GeoPoint position;
        private boolean following = true;

        LocationMap(Context context) {
            super(context, null);
            streets.setContentDescription(context.getString(R.string.shuttle_location_map_description));
            marker = new Marker(streets);
            marker.setIcon(shuttleIcon());
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            marker.setInfoWindow(null);
            marker.setOnMarkerClickListener((selected, map) -> true);
            View recenter = findViewById(R.id.recenterRoute);
            recenter.setVisibility(VISIBLE);
            recenter.setOnClickListener(v -> {
                following = true;
                center();
            });
        }

        void showFix(GeoPoint fix) {
            boolean first = position == null;
            position = fix;
            marker.setPosition(fix);
            if (first) streets.getOverlays().add(marker);
            if (following) center();
            streets.invalidate();
        }

        void clearFix() {
            pause();
            streets.getOverlays().remove(marker);
            position = null;
            following = true;
        }

        @Override void releaseCamera() {
            following = false;
        }

        private void center() {
            if (position != null) {
                streets.getController().setZoom(STREET_ZOOM);
                streets.getController().setCenter(position);
            }
        }
    }
}
