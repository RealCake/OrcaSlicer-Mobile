package ru.ytkab0bp.slicebeam.components;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;

import androidx.appcompat.widget.AppCompatEditText;

import ru.ytkab0bp.slicebeam.R;
import ru.ytkab0bp.slicebeam.theme.ThemesRepo;
import ru.ytkab0bp.slicebeam.utils.ViewUtils;

/**
 * One search field for every long, scrollable selection in the app (printer and filament lists in
 * the setup wizard, the settings/preset pages). Keeping it in one place is what makes the control
 * look and behave the same everywhere: themed colours, the same corner radius, the same hint and
 * the same filtering hook.
 */
public class SearchField extends AppCompatEditText {
    public interface QueryListener {
        void onQuery(String query);
    }

    private QueryListener listener;

    public SearchField(Context ctx) {
        super(ctx);
        setSingleLine(true);
        setInputType(InputType.TYPE_CLASS_TEXT);
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        setHint("Search");
        setGravity(Gravity.CENTER_VERTICAL);
        setPaddingRelative(ViewUtils.dp(12), ViewUtils.dp(8), ViewUtils.dp(12), ViewUtils.dp(8));
        applyTheme();
        addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (listener != null) listener.onQuery(s.toString().trim().toLowerCase(java.util.Locale.ROOT));
            }
        });
    }

    public SearchField setHintText(String hint) {
        setHint(hint);
        return this;
    }

    public SearchField onQuery(QueryListener listener) {
        this.listener = listener;
        return this;
    }

    /** Re-applies colours; call from onApplyTheme / onBindView since the app paints its own palette. */
    public void applyTheme() {
        int primary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int secondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);
        setTextColor(primary);
        setHintTextColor(secondary);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ViewUtils.dp(20));
        bg.setColor(ThemesRepo.getColor(R.attr.dividerColor));
        bg.setStroke(ViewUtils.dp(1), ThemesRepo.getColor(R.attr.dividerContrastColor));
        setBackground(bg);

        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search_24, 0, 0, 0);
        setCompoundDrawablePadding(ViewUtils.dp(8));
        android.graphics.drawable.Drawable icon = getCompoundDrawablesRelative()[0];
        if (icon != null) icon.setTint(secondary);
    }
}
