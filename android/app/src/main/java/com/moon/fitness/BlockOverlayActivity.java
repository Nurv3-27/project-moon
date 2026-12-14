package com.moon.fitness;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Full-screen Project Moon focus overlay Activity launched as the escalation
 * fallback when GLOBAL_ACTION_BACK cannot dismiss Instagram Reels.
 */
public class BlockOverlayActivity extends Activity {

    public static final String EXTRA_REASON = "moon_block_reason";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#050508"));
        int padH = dpToPx(28);
        int padV = dpToPx(40);
        root.setPadding(padH, padV, padH, padV);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        int cardPad = dpToPx(24);
        card.setPadding(cardPad, cardPad, cardPad, cardPad);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#0D0D12"));
        cardBg.setCornerRadius(dpToPx(20));
        cardBg.setStroke(dpToPx(1), Color.parseColor("#55E0506A"));
        card.setBackground(cardBg);

        TextView kicker = new TextView(this);
        kicker.setText("PROJECT MOON • FOCUS SHIELD");
        kicker.setTextColor(Color.parseColor("#E0506A"));
        kicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        kicker.setGravity(Gravity.CENTER);
        kicker.setLetterSpacing(0.12f);

        TextView title = new TextView(this);
        title.setText("Reels Restricted");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        titleLp.topMargin = dpToPx(12);
        title.setLayoutParams(titleLp);

        TextView desc = new TextView(this);
        desc.setText("Instagram Reels is locked by Project Moon.\nDirect Messages remain available — protect your focus and return to your Odyssey.");
        desc.setTextColor(Color.parseColor("#A1A1AA"));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        desc.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        descLp.topMargin = dpToPx(12);
        descLp.bottomMargin = dpToPx(24);
        desc.setLayoutParams(descLp);

        Button returnBtn = new Button(this);
        returnBtn.setText("RETURN TO PROJECT MOON");
        returnBtn.setTextColor(Color.WHITE);
        returnBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        returnBtn.setTypeface(Typeface.DEFAULT_BOLD);
        returnBtn.setAllCaps(true);

        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(Color.parseColor("#E0506A"));
        btnBg.setCornerRadius(dpToPx(12));
        returnBtn.setBackground(btnBg);

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(48)
        );
        returnBtn.setLayoutParams(btnLp);
        returnBtn.setOnClickListener(v -> {
            Intent main = new Intent(this, MainActivity.class);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(main);
            finish();
        });

        card.addView(kicker);
        card.addView(title);
        card.addView(desc);
        card.addView(returnBtn);

        root.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        setContentView(root);
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }
}
