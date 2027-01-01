package app.morphe.extension.newx.timeline;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.morphe.extension.crimera.settings.CustomScreenFragment;
import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.newx.settings.NewXSettingsActivity;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.StringRef;

@SuppressWarnings("deprecation")
public final class AccountLocationPickerFragment extends CustomScreenFragment
        implements AccountLocationAdapter.Listener {
    private final Set<String> blockedCodes = new LinkedHashSet<>();
    private AccountLocationAdapter adapter;
    private EditText search;
    private TextView emptyState;

    @Override
    public View onCreateView(
            LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        Context context = requireContext();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(SettingsUi.backgroundColor(context));

        search = SettingsUi.textInput(
                context,
                StringRef.str("piko_newx_account_location_search_hint"),
                InputType.TYPE_CLASS_TEXT
        );
        search.setSingleLine(true);
        root.addView(search, new LinearLayout.LayoutParams(-1, -2));
        root.addView(SettingsUi.divider(context));

        FrameLayout listContainer = new FrameLayout(context);
        root.addView(listContainer, new LinearLayout.LayoutParams(-1, 0, 1f));

        ListView list = new ListView(context);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setClipToPadding(false);
        list.setPadding(0, Theme.dpToPx(context, 4f), 0, Theme.dpToPx(context, 24f));
        adapter = new AccountLocationAdapter(context, this);
        list.setAdapter(adapter);
        listContainer.addView(list, new FrameLayout.LayoutParams(-1, -1));

        emptyState = new TextView(context);
        emptyState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        emptyState.setTextColor(Theme.secondaryText(context));
        emptyState.setGravity(Gravity.CENTER);
        emptyState.setText(StringRef.str("piko_newx_account_location_no_results"));
        int emptyPadding = Theme.dpToPx(context, 32f);
        emptyState.setPadding(emptyPadding, emptyPadding, emptyPadding, emptyPadding);
        emptyState.setVisibility(View.GONE);
        listContainer.addView(emptyState, new FrameLayout.LayoutParams(-1, -1));

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                refresh();
            }

            @Override
            public void afterTextChanged(Editable value) {
            }
        });

        reloadBlockedCodes();
        refresh();
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        Activity activity = getActivity();
        if (activity instanceof NewXSettingsActivity settingsActivity) {
            settingsActivity.setPageTitle(StringRef.str("piko_newx_account_location_title"));
        }
        reloadBlockedCodes();
        refresh();
    }

    @Override
    public void onToggle(AccountLocationFilter.LocationOption option, boolean blocked) {
        if (blocked) {
            blockedCodes.add(option.code);
        } else {
            blockedCodes.remove(option.code);
        }
        AccountLocationFilter.writeBlockedCodes(blockedCodes);
    }

    private void reloadBlockedCodes() {
        blockedCodes.clear();
        blockedCodes.addAll(AccountLocationFilter.readBlockedCodes());
    }

    private void refresh() {
        if (adapter == null || emptyState == null) return;
        String query = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<AccountLocationFilter.LocationOption> catalog = AccountLocationFilter.locationCatalog();
        List<AccountLocationFilter.LocationOption> filtered;
        if (query.isEmpty()) {
            filtered = catalog;
        } else {
            filtered = new ArrayList<>();
            for (AccountLocationFilter.LocationOption option : catalog) {
                if (option.searchText.contains(query)) {
                    filtered.add(option);
                }
            }
        }
        adapter.submit(filtered, blockedCodes);
        emptyState.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private Context requireContext() {
        Activity activity = getActivity();
        if (activity == null) {
            throw new IllegalStateException("Account location picker activity is missing");
        }
        return activity;
    }
}
