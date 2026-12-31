package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.List;

/** Shared by the welcome page and the city picker over an offline map. */
final class CityGrid {
    interface Action { void run(City city); }

    private final View root;
    private final Context context;
    private final int spacing;

    CityGrid(View root) {
        this.root = root;
        context = root.getContext();
        boolean compact = root.getId() == R.id.welcome && context.getResources().getConfiguration().screenHeightDp < 680;
        spacing = dp(compact ? 2 : 3);
    }

    void fill(List<City> cities, City current, Action select, Action requestDelete) {
        LinearLayout grid = root.findViewById(R.id.grid);
        grid.removeAllViews();
        Configuration config = context.getResources().getConfiguration();
        int columns = config.fontScale > 1.6f ? 2 : config.screenWidthDp < 356 || config.fontScale > 1.25f ? 3 : 4;
        boolean anySaved = false;
        for (int i = 0; i < cities.size(); i += columns) {
            LinearLayout row = new LinearLayout(context);
            grid.addView(row, new LinearLayout.LayoutParams(-1, -2));
            for (int j = i; j < i + columns; j++) {
                // Reserve margins as well as width for the vacant cells in the final row.
                if (j >= cities.size()) {
                    row.addView(new View(context), layout());
                    continue;
                }
                City city = cities.get(j);
                boolean saved = MapStorage.mapFile(context, city).length() > 0;
                anySaved |= saved;
                View cell = cell(city, city.id.equals(current.id), saved, select, requestDelete);
                row.addView(cell, layout());
            }
        }
        root.findViewById(R.id.legend).setVisibility(anySaved ? View.VISIBLE : View.GONE);
    }

    private View cell(City city, boolean selected, boolean saved, Action select, Action requestDelete) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setText(city.label);
        button.setContentDescription(saved ? context.getString(R.string.saved_city, city.label) : city.label);
        button.setTextSize(16);
        button.setTextColor(context.getResources().getColor(selected ? R.color.teal : R.color.ink));
        button.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        button.setBackgroundResource(R.drawable.city);
        button.setIncludeFontPadding(false);
        button.setPadding(dp(3), dp(3), dp(3), dp(3));
        button.setMinHeight(dp(48));
        button.setSelected(selected);
        button.setOnClickListener(view -> select.run(city));

        FrameLayout cell = new FrameLayout(context);
        cell.addView(button, new FrameLayout.LayoutParams(-1, -2));
        if (saved) {
            button.setOnLongClickListener(view -> {
                requestDelete.run(city);
                return true;
            });
            View dot = new View(context);
            dot.setBackgroundResource(R.drawable.saved);
            FrameLayout.LayoutParams mark = new FrameLayout.LayoutParams(dp(7), dp(7), Gravity.TOP | Gravity.END);
            mark.setMargins(dp(7), dp(7), dp(7), 0);
            cell.addView(dot, mark);
        }
        return cell;
    }

    private LinearLayout.LayoutParams layout() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMargins(dp(4), spacing, dp(4), spacing);
        return params;
    }

    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
}
