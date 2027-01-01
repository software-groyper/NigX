package app.morphe.extension.newx.timeline;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.text.NumberFormat;

import app.morphe.extension.crimera.settings.CustomScreenFragment;
import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.crimera.ui.ButtonView;
import app.morphe.extension.crimera.ui.DialogView;
import app.morphe.extension.newx.settings.NewXSettingsActivity;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.StringRef;

/** Displays all-time counts of hidden posts and unique hidden accounts. */
@SuppressWarnings("deprecation")
public final class HiddenStatsFragment extends CustomScreenFragment {
    private TextView postsCountView;
    private TextView accountsCountView;
    private ButtonView resetButton;

    @Override
    public View onCreateView(
            LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        Context context = requireContext();

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(SettingsUi.backgroundColor(context));

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = Theme.dpToPx(context, 20f);
        content.setPadding(padding, Theme.dpToPx(context, 16f), padding, Theme.dpToPx(context, 32f));
        scroll.addView(content, new ViewGroup.LayoutParams(-1, -2));

        TextView description = SettingsUi.summaryText(context);
        description.setText(StringRef.str("piko_newx_hidden_stats_description"));
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(-1, -2);
        descParams.bottomMargin = Theme.dpToPx(context, 20f);
        content.addView(description, descParams);

        postsCountView = addStatRow(
                context,
                content,
                StringRef.str("piko_newx_hidden_stats_posts_label")
        );
        content.addView(SettingsUi.divider(context));

        accountsCountView = addStatRow(
                context,
                content,
                StringRef.str("piko_newx_hidden_stats_accounts_label")
        );
        content.addView(SettingsUi.divider(context));

        resetButton = new ButtonView(
                context,
                ButtonView.ButtonStyle.TONAL,
                StringRef.str("piko_newx_hidden_stats_reset")
        );
        resetButton.setOnClickListener(ignored -> confirmReset());
        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(-1, -2);
        resetParams.topMargin = Theme.dpToPx(context, 24f);
        content.addView(resetButton, resetParams);

        refresh();
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        Activity activity = getActivity();
        if (activity instanceof NewXSettingsActivity settingsActivity) {
            settingsActivity.setPageTitle(StringRef.str("piko_newx_hidden_stats_title"));
        }
        refresh();
    }

    private TextView addStatRow(Context context, LinearLayout parent, CharSequence label) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, Theme.dpToPx(context, 16f), 0, Theme.dpToPx(context, 16f));

        TextView valueView = SettingsUi.titleText(context);
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        valueView.setTypeface(Typeface.create(valueView.getTypeface(), Typeface.BOLD));
        valueView.setTextColor(Theme.primaryText(context));
        row.addView(valueView, new LinearLayout.LayoutParams(-1, -2));

        TextView labelView = SettingsUi.summaryText(context);
        labelView.setText(label);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
        labelParams.topMargin = Theme.dpToPx(context, 4f);
        row.addView(labelView, labelParams);

        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return valueView;
    }

    private void refresh() {
        if (postsCountView == null || accountsCountView == null) return;
        HiddenStatsStore.Snapshot stats = HiddenStatsStore.snapshot();
        NumberFormat format = NumberFormat.getIntegerInstance();
        postsCountView.setText(format.format(stats.postsHidden));
        accountsCountView.setText(format.format(stats.accountsHidden));
        if (resetButton != null) {
            resetButton.setEnabled(stats.postsHidden > 0L || stats.accountsHidden > 0L);
        }
    }

    private void confirmReset() {
        Activity activity = getActivity();
        if (activity == null) return;
        DialogView dialog = new DialogView(activity)
                .setTitle(StringRef.str("piko_newx_hidden_stats_reset_title"))
                .setSubtitle(StringRef.str("piko_newx_hidden_stats_reset_message"));
        dialog.getDialog().setCanceledOnTouchOutside(true);

        ButtonView cancel = new ButtonView(
                activity,
                ButtonView.ButtonStyle.TEXT,
                StringRef.str("piko_newx_settings_cancel")
        );
        cancel.setOnClickListener(ignored -> dialog.dismiss());

        ButtonView confirm = new ButtonView(
                activity,
                ButtonView.ButtonStyle.TEXT,
                StringRef.str("piko_newx_hidden_stats_reset_confirm")
        );
        confirm.setTextColor(Color.rgb(244, 33, 46));
        confirm.setOnClickListener(ignored -> {
            dialog.dismiss();
            HiddenStatsStore.reset();
            refresh();
        });

        dialog.addButton(cancel);
        dialog.addButton(confirm);
        dialog.show();
    }

    private Context requireContext() {
        Activity activity = getActivity();
        if (activity == null) {
            throw new IllegalStateException("Hidden stats activity is missing");
        }
        return activity;
    }
}
