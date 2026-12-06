package com.shuttle.mobile.ui;

import android.app.Dialog;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.shuttle.mobile.R;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.ToIntFunction;

final class AddFleetUnitForm {
    private record Field(EditText input, TextView error, ToIntFunction<String> errorFor) {
        String value() {
            return input.getText().toString().trim();
        }

        boolean validate() {
            int message = errorFor.applyAsInt(value());
            return FieldUi.showInlineError(input, error, message == 0 ? null : input.getContext().getString(message));
        }
    }

    private final Field unitNumber, plateNumber, vehicleModel;
    private final Field[] fields;
    private final View save;
    private final TextView error;
    private final Dialog page;
    private final BooleanSupplier active;
    private final Runnable onSaved;
    private boolean validationStarted;

    static void show(LinearLayout form, BooleanSupplier active, Runnable onSaved) {
        new AddFleetUnitForm(form, active, onSaved);
    }

    private AddFleetUnitForm(LinearLayout form, BooleanSupplier active, Runnable onSaved) {
        this.active = active;
        this.onSaved = onSaved;
        LayoutInflater.from(form.getContext()).inflate(R.layout.form_add_fleet_unit, form);
        unitNumber = new Field(form.findViewById(R.id.etFleetUnitNumber), form.findViewById(R.id.tvFleetUnitNumberError),
                value -> value.isEmpty() || value.contains(" ") ? R.string.fleet_unit_number_invalid : 0);
        plateNumber = new Field(form.findViewById(R.id.etFleetPlateNumber), form.findViewById(R.id.tvFleetPlateNumberError),
                value -> value.isEmpty() ? R.string.fleet_plate_number_required : 0);
        vehicleModel = new Field(form.findViewById(R.id.etFleetVehicleModel), form.findViewById(R.id.tvFleetVehicleModelError),
                AddFleetUnitForm::vehicleModelError);
        fields = new Field[]{unitNumber, plateNumber, vehicleModel};
        save = form.findViewById(R.id.btnFleetSaveUnit);
        error = form.findViewById(R.id.tvFleetAddError);
        for (Field field : fields) {
            FieldUi.onChange(field.input(), () -> {
                error.setVisibility(View.GONE);
                if (validationStarted) field.validate();
            });
        }

        page = WorkerDialogs.showDetailPage(form.getContext(), "Add Fleet Unit", form);
        if (page.getWindow() != null) {
            page.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        save.setOnClickListener(v -> save());
    }

    private static int vehicleModelError(String value) {
        if (FieldUi.isBlank(value)) return R.string.fleet_vehicle_model_required;
        return value.length() > 80 || value.chars().anyMatch(Character::isISOControl)
                ? R.string.fleet_vehicle_model_invalid : 0;
    }

    private void save() {
        validationStarted = true;
        error.setVisibility(View.GONE);
        boolean valid = true;
        for (Field field : fields) {
            valid &= field.validate();
        }
        if (!valid) return;

        JSONObject body = new JSONObject();
        try {
            body.put("shuttleId", unitNumber.value()).put("plateNumber", plateNumber.value())
                    .put("vehicleModel", vehicleModel.value());
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }

        String token = Session.getToken();
        setSaving(true);
        FleetApi.post("/shuttles", body, new FleetApi.Callback() {
            private boolean activeRequest() {
                return page.isShowing() && active.getAsBoolean() && Objects.equals(token, Session.getToken());
            }

            @Override public void onSuccess(JSONObject result) {
                if (!activeRequest()) return;
                page.dismiss();
                onSaved.run();
            }

            @Override public void onError(int status, String message) {
                if (!activeRequest()) return;
                setSaving(false);
                showServerError(status, message);
            }
        });
    }

    private void showServerError(int status, String message) {
        if (status == 409 && message.startsWith("This shuttle ID ")) {
            FieldUi.showInlineError(unitNumber.input(), unitNumber.error(), message);
        } else if (status == 409 && message.startsWith("Plate number already used by ")) {
            FieldUi.showInlineError(plateNumber.input(), plateNumber.error(), message);
        } else {
            error.setText(message);
            error.setVisibility(View.VISIBLE);
        }
    }

    private void setSaving(boolean saving) {
        save.setEnabled(!saving);
        for (Field field : fields) {
            field.input().setEnabled(!saving);
        }
        page.setCancelable(!saving);
        page.findViewById(R.id.btnDetailBack).setEnabled(!saving);
    }
}
