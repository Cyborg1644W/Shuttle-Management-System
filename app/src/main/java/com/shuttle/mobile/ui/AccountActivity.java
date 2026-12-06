package com.shuttle.mobile.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shuttle.common.Role;
import com.shuttle.mobile.R;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/** Profile editing and assignment notifications for both roles. */
public final class AccountActivity extends AppCompatActivity {
    private static final Pattern PHILIPPINE_MOBILE = Pattern.compile("(?:0|\\+63)9[0-9]{9}");

    private EditText firstName, lastName, email, phone;
    private TextView firstNameMessage, lastNameMessage, emailMessage, phoneMessage, error;
    private boolean validationStarted;
    private boolean saving;
    private NotificationsPage notificationsPage;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Session.isSignedIn()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        if (getIntent().getBooleanExtra("notifications", false)) {
            setContentView(R.layout.activity_notifications);
            findViewById(R.id.btnNotificationsBack).setOnClickListener(v -> finish());
            notificationsPage = new NotificationsPage(this);
            return;
        }
        setContentView(R.layout.activity_edit_operator_profile);
        findViewById(R.id.btnAccountBack).setOnClickListener(v -> onBackPressed());
        firstName = findViewById(R.id.etAccountFirstName);
        lastName = findViewById(R.id.etAccountLastName);
        email = findViewById(R.id.etAccountEmail);
        phone = findViewById(R.id.etAccountPhone);
        // Keep the phone keypad while preserving pasted text for validation.
        phone.setRawInputType(InputType.TYPE_CLASS_PHONE);
        firstNameMessage = findViewById(R.id.tvAccountFirstNameError);
        lastNameMessage = findViewById(R.id.tvAccountLastNameError);
        emailMessage = findViewById(R.id.tvAccountEmailError);
        phoneMessage = findViewById(R.id.tvAccountPhoneError);
        error = findViewById(R.id.tvAccountError);
        watchProfileField(firstName, firstNameMessage, AccountActivity::firstNameError);
        watchProfileField(lastName, lastNameMessage, AccountActivity::lastNameError);
        watchProfileField(email, emailMessage, AccountActivity::emailError);
        watchProfileField(phone, phoneMessage, AccountActivity::phoneError);
        findViewById(R.id.btnAccountSave).setOnClickListener(v -> save());
        ((TextView) findViewById(R.id.tvAccountTitle)).setText(R.string.operator_profile_title_edit);
        fillForm(currentName());
    }

    private String currentName() {
        return Session.getName() == null ? "" : Session.getName().trim();
    }

    private void fillForm(String name) {
        ((TextView) findViewById(R.id.tvAccountName)).setText(name);
        ((TextView) findViewById(R.id.tvAccountFormRole)).setText(Session.getRole() == Role.DRIVER
                ? R.string.driver_profile_role_value : R.string.operator_profile_role_value);
        // Keep every part of a stored name; an unchanged edit round-trips the original full name.
        int split = name.lastIndexOf(' ');
        firstName.setText(split < 0 ? name : name.substring(0, split));
        lastName.setText(split < 0 ? "" : name.substring(split + 1));
        email.setText(Session.getEmail());
        phone.setText(Session.getPhone());
    }

    private void watchProfileField(EditText field, TextView message, ToIntFunction<String> validate) {
        FieldUi.onChange(field, () -> {
            if (validationStarted) showFieldError(field, message, validate.applyAsInt(field.getText().toString().trim()));
        });
    }

    private boolean showFieldError(EditText field, TextView message, int errorRes) {
        return FieldUi.showInlineError(field, message, errorRes == 0 ? null : getString(errorRes));
    }

    private static int firstNameError(String value) {
        return FieldUi.isBlank(value) ? R.string.profile_first_name_required : 0;
    }

    private static int lastNameError(String value) {
        return FieldUi.isBlank(value) ? R.string.profile_last_name_required : 0;
    }

    private static int emailError(String value) {
        if (FieldUi.isBlank(value)) return R.string.profile_email_required;
        return FieldUi.isGmailAddress(value) ? 0 : R.string.profile_email_invalid;
    }

    private static int phoneError(String value) {
        return value.isEmpty() || PHILIPPINE_MOBILE.matcher(value).matches() ? 0 : R.string.profile_phone_invalid;
    }

    private void save() {
        if (saving) return;
        validationStarted = true;
        error.setVisibility(View.GONE);
        String first = firstName.getText().toString().trim();
        String last = lastName.getText().toString().trim();
        String e = email.getText().toString().trim();
        boolean firstValid = showFieldError(firstName, firstNameMessage, firstNameError(first));
        boolean lastValid = showFieldError(lastName, lastNameMessage, lastNameError(last));
        boolean emailValid = showFieldError(email, emailMessage, emailError(e));
        String p = phone.getText().toString().trim();
        boolean phoneValid = showFieldError(phone, phoneMessage, phoneError(p));
        if (!firstValid || !lastValid || !emailValid || !phoneValid) return;
        String n = first + " " + last;
        JSONObject body = new JSONObject();
        try { body.put("fullName", n).put("email", e).put("phone", p); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        String token = Session.getToken();
        String id = Session.getEmployeeId();
        Role role = Session.getRole();
        setSaving(true);
        FleetApi.put("/workers/" + FleetApi.encode(id), body, new FleetApi.Callback() {
            private boolean active() {
                return !isFinishing() && !isDestroyed() && java.util.Objects.equals(token, Session.getToken());
            }
            @Override public void onSuccess(JSONObject result) {
                if (!active()) return;
                setSaving(false);
                Session.start(token, id, result.optString("fullName", n),
                        result.optString("email", e), result.optString("phone", p), role);
                setResult(RESULT_OK);
                finish();
            }

            @Override public void onError(int status, String message) {
                if (!active()) return;
                setSaving(false);
                showError(message);
            }
        });
    }

    private void setSaving(boolean value) {
        saving = value;
        findViewById(R.id.btnAccountSave).setEnabled(!value);
    }

    @Override protected void onResume() {
        super.onResume();
        if (notificationsPage != null) notificationsPage.resume();
    }

    @Override protected void onPause() {
        if (notificationsPage != null) notificationsPage.pause();
        super.onPause();
    }

    static void confirmSignOut(AppCompatActivity activity, Runnable signOut) {
        View content = activity.getLayoutInflater().inflate(R.layout.dialog_sign_out, null);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setView(content)
                .create();
        content.findViewById(R.id.btnSignOutCancel).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.btnSignOutConfirm).setOnClickListener(v -> {
            dialog.dismiss();
            signOut.run();
        });
        dialog.show();
    }

    private void showError(String message) { error.setText(message); error.setVisibility(View.VISIBLE); }
    @Override public void onBackPressed() {
        if (!saving) super.onBackPressed();
    }
}
