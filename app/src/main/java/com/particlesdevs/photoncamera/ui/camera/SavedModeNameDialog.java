package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.util.Log;
import java.util.function.Consumer;

final class SavedModeNameDialog {
    private SavedModeNameDialog() {}

    static AlertDialog show(Context context, Consumer<String> save) {
        EditText name = new EditText(context);
        name.setId(android.R.id.edit);
        name.setHint(R.string.saved_mode_name);
        name.setContentDescription(context.getString(R.string.saved_mode_name));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setSingleLine();
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.saved_mode_save)
                .setView(name)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnDismissListener(ignored -> retire(dialog));
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> dismiss(dialog));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!dialog.isShowing()) {
                Log.w("SavedModeNameDialog", "Ignoring a retired save dialog");
                retire(dialog);
                return;
            }
            try {
        save.accept(name.getText().toString());
        dismiss(dialog);
            } catch (IllegalArgumentException | IllegalStateException | ClassCastException error) {
        Log.e("SavedModeNameDialog", "Unable to save current camera mode", error);
        name.setError(context.getString(R.string.saved_mode_error));
            }
        });
        return dialog;
    }

    static void dismiss(AlertDialog dialog) {
        retire(dialog);
        dialog.dismiss();
    }

    private static void retire(AlertDialog dialog) {
        for (int button : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE}) {
            var view = dialog.getButton(button);
            if (view != null) {
        view.setOnClickListener(null);
        view.setClickable(false);
        view.setEnabled(false);
            }
        }
    }
}
