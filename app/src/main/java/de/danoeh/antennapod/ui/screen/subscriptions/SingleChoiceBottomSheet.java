package de.danoeh.antennapod.ui.screen.subscriptions;

import android.content.Context;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.ui.common.ThemeUtils;

public final class SingleChoiceBottomSheet {
    public interface OnItemSelectedListener {
        void onSelected(int index);
    }

    private SingleChoiceBottomSheet() {
    }

    public static BottomSheetDialog show(@NonNull Context context,
                                         @NonNull CharSequence title,
                                         @NonNull String[] items,
                                         int selectedIndex,
                                         @NonNull OnItemSelectedListener listener) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LayoutInflater inflater = LayoutInflater.from(context);
        View contentView = inflater.inflate(R.layout.bottom_sheet_single_choice, null);
        TextView titleView = contentView.findViewById(R.id.sheetTitle);
        titleView.setText(title);
        LinearLayout container = contentView.findViewById(R.id.sheetItemsContainer);
        int selectedColor = ThemeUtils.getColorFromAttr(context, R.attr.colorPrimary);

        for (int i = 0; i < items.length; i++) {
            final int index = i;
            View itemView = inflater.inflate(R.layout.bottom_sheet_single_choice_item, container, false);
            TextView labelView = itemView.findViewById(R.id.itemLabel);
            ImageView checkView = itemView.findViewById(R.id.itemCheck);
            labelView.setText(items[i]);
            if (i == selectedIndex) {
                labelView.setTextColor(selectedColor);
                labelView.setTypeface(labelView.getTypeface(), Typeface.BOLD);
                checkView.setVisibility(View.VISIBLE);
            }
            itemView.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                listener.onSelected(index);
                dialog.dismiss();
            });
            container.addView(itemView);
        }

        dialog.setContentView(contentView);
        dialog.show();
        return dialog;
    }
}
