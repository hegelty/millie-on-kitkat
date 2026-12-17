package com.google.android.material.button;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.Button;

/** AboutLibraries' three header links need Button, without Material ripples. */
public final class MaterialButton extends Button {
    public MaterialButton(Context context, AttributeSet attrs) {
        super(context, attrs);
    }
}
