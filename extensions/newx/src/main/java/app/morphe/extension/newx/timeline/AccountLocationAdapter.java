package app.morphe.extension.newx.timeline;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.StringRef;

@SuppressWarnings("deprecation")
final class AccountLocationAdapter extends BaseAdapter {
    interface Listener {
        void onToggle(AccountLocationFilter.LocationOption option, boolean blocked);
    }

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_OPTION = 1;

    private final Context context;
    private final Listener listener;
    private List<Object> items = Collections.emptyList();
    private Set<String> blockedCodes = Collections.emptySet();

    AccountLocationAdapter(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    void submit(List<AccountLocationFilter.LocationOption> options, Set<String> blocked) {
        blockedCodes = blocked;
        List<Object> built = new ArrayList<>(options.size() + 2);
        boolean addedRegionsHeader = false;
        boolean addedCountriesHeader = false;
        for (AccountLocationFilter.LocationOption option : options) {
            if (option.region) {
                if (!addedRegionsHeader) {
                    built.add(StringRef.str("piko_newx_account_location_section_regions"));
                    addedRegionsHeader = true;
                }
            } else if (!addedCountriesHeader) {
                built.add(StringRef.str("piko_newx_account_location_section_countries"));
                addedCountriesHeader = true;
            }
            built.add(option);
        }
        items = built;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        Object item = items.get(position);
        if (item instanceof AccountLocationFilter.LocationOption option) {
            return option.code.hashCode();
        }
        return item.hashCode();
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position) instanceof AccountLocationFilter.LocationOption
                ? VIEW_TYPE_OPTION
                : VIEW_TYPE_HEADER;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int position) {
        return items.get(position) instanceof AccountLocationFilter.LocationOption;
    }

    @Override
    public View getView(int position, View reusableView, ViewGroup parent) {
        Object item = items.get(position);
        if (!(item instanceof AccountLocationFilter.LocationOption option)) {
            TextView header = reusableView instanceof TextView existing
                    ? existing
                    : createHeaderView();
            header.setText((CharSequence) item);
            return header;
        }

        Row row;
        if (reusableView instanceof LinearLayout && reusableView.getTag() instanceof Row existing) {
            row = existing;
        } else {
            row = createRow();
            reusableView = row.root;
            reusableView.setTag(row);
        }

        row.emoji.setText(option.emoji);
        row.name.setText(option.displayName);
        row.toggle.setOnCheckedChangeListener(null);
        row.toggle.setChecked(blockedCodes.contains(option.code), false);
        row.toggle.setOnCheckedChangeListener(checked -> listener.onToggle(option, checked));
        row.root.setOnClickListener(ignored -> row.toggle.toggle(true));
        return reusableView;
    }

    private TextView createHeaderView() {
        TextView header = SettingsUi.summaryText(context);
        header.setTextColor(Theme.primaryAccent(context));
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        header.setTypeface(Typeface.create(header.getTypeface(), Typeface.BOLD));
        header.setPadding(
                Theme.dpToPx(context, 20f),
                Theme.dpToPx(context, 16f),
                Theme.dpToPx(context, 20f),
                Theme.dpToPx(context, 8f)
        );
        return header;
    }

    private Row createRow() {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setMinimumHeight(Theme.dpToPx(context, 56f));
        root.setPadding(
                Theme.dpToPx(context, 20f),
                Theme.dpToPx(context, 8f),
                Theme.dpToPx(context, 16f),
                Theme.dpToPx(context, 8f)
        );
        SettingsUi.applyRippleBackground(root);

        TextView emoji = new TextView(context);
        emoji.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        emoji.setIncludeFontPadding(false);
        emoji.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams emojiParams = new LinearLayout.LayoutParams(
                Theme.dpToPx(context, 32f),
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        emojiParams.setMarginEnd(Theme.dpToPx(context, 12f));
        root.addView(emoji, emojiParams);

        TextView name = SettingsUi.titleText(context);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
        );
        nameParams.setMarginEnd(Theme.dpToPx(context, 12f));
        root.addView(name, nameParams);

        SettingsUi.SwitchControl toggle = new SettingsUi.SwitchControl(context);
        toggle.setInteractive(true);
        root.addView(toggle, new LinearLayout.LayoutParams(
                Theme.dpToPx(context, 52f),
                Theme.dpToPx(context, 32f)
        ));

        return new Row(root, emoji, name, toggle);
    }

    private static final class Row {
        final LinearLayout root;
        final TextView emoji;
        final TextView name;
        final SettingsUi.SwitchControl toggle;

        Row(LinearLayout root, TextView emoji, TextView name, SettingsUi.SwitchControl toggle) {
            this.root = root;
            this.emoji = emoji;
            this.name = name;
            this.toggle = toggle;
        }
    }
}
