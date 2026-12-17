package com.google.android.material.card;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * KitKat container for AboutLibraries' listitem_opensource. Its holder casts
 * the root to MaterialCardView and only calls setCardBackgroundColor(int).
 * The bundled CardView unconditionally selects CardViewApi21Impl.
 */
public final class MaterialCardView extends FrameLayout {
    public MaterialCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setCardBackgroundColor(int color) {
        setBackgroundColor(color);
    }
}
