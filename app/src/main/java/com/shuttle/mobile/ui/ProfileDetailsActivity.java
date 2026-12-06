package com.shuttle.mobile.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.IdRes;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;

import com.shuttle.common.Role;
import com.shuttle.mobile.R;

public final class ProfileDetailsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Session.isSignedIn()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_operator_profile);
        if (Session.getRole() == Role.DRIVER) {
            ((TextView) findViewById(R.id.tvProfileRoleBadge)).setText(R.string.driver_profile_badge);
            ((TextView) findViewById(R.id.tvProfileRole)).setText(R.string.driver_profile_role_value);
        }
        View saved = findViewById(R.id.tvOperatorProfileSaved);
        saved.setOnClickListener(v -> v.setVisibility(View.GONE));
        ActivityResultLauncher<Intent> editProfile = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK) {
                saved.setVisibility(View.VISIBLE);
            }
        });
        findViewById(R.id.btnAccountBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnOperatorProfileEdit).setOnClickListener(v -> {
            saved.setVisibility(View.GONE);
            editProfile.launch(new Intent(this, AccountActivity.class));
        });
        findViewById(R.id.btnOperatorProfileSignOut).setOnClickListener(v ->
                AccountActivity.confirmSignOut(this, this::signOut));
    }

    private void signOut() {
        if (Session.getRole() == Role.DRIVER) {
            DriverActivity.signOut(this);
        } else {
            OperatorActivity.signOut(this);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        if (!Session.isSignedIn()) {
            finish();
            return;
        }

        String name = Session.getName();
        setValue(R.id.tvOperatorProfileName, name, R.string.profile_not_provided);
        setValue(R.id.tvOperatorProfileFullName, name, R.string.profile_not_provided);
        setValue(R.id.tvOperatorProfileEmail, Session.getEmail(), R.string.profile_not_provided);
        setValue(R.id.tvOperatorProfileMobile, Session.getPhone(), R.string.profile_phone_unknown);
    }

    private void setValue(@IdRes int id, String value, @StringRes int fallback) {
        TextView field = findViewById(id);
        field.setText(value == null || FieldUi.isBlank(value) ? getString(fallback) : value);
    }
}
