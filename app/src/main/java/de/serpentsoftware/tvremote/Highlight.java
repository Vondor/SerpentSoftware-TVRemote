package de.serpentsoftware.tvremote;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.ImageView;

/**
 * The press confirmation: a light-blue circle behind the pressed key that fades out once the command
 * went out to the TV, red when it could not be sent. App tiles get a ring around the artwork instead,
 * since their picture would hide anything behind it. Main thread only.
 */
final class Highlight {
    static final int SENT = 0xFF6BBFFF, FAILED = 0xFFE05555;
    private static final long HOLD_MS = 120, FADE_MS = 480;

    private Highlight() {}

    static void flash(View v, boolean sent) {
        if (v == null || !v.isAttachedToWindow()) return;
        int color = sent ? SENT : FAILED;
        Object running = v.getTag(R.id.highlight_animator);
        if (running instanceof Animator) ((Animator) running).cancel();   // restores the view first

        boolean tile = v instanceof ImageView;
        GradientDrawable glow = new GradientDrawable();
        if (tile) {
            float r = 12 * v.getResources().getDisplayMetrics().density;
            glow.setShape(GradientDrawable.RECTANGLE);
            glow.setCornerRadius(r);
            glow.setStroke(Math.round(3 * v.getResources().getDisplayMetrics().density), color);
            glow.setColor(color & 0x40FFFFFF);
            v.setForeground(glow);
        } else {
            glow.setShape(GradientDrawable.OVAL);
            glow.setColor(color);
            Drawable original = v.getBackground();
            v.setTag(R.id.highlight_background, original == null ? NONE : original);
            v.setBackground(original == null ? glow : new LayerDrawable(new Drawable[] {original, glow}));
        }

        ValueAnimator fade = ValueAnimator.ofInt(255, 0);
        fade.setStartDelay(HOLD_MS);
        fade.setDuration(FADE_MS);
        fade.addUpdateListener(a -> {
            glow.setAlpha((Integer) a.getAnimatedValue());
            v.invalidate();
        });
        fade.addListener(new AnimatorListenerAdapter() {
            private boolean done;

            @Override
            public void onAnimationCancel(Animator a) {
                restore();
            }

            @Override
            public void onAnimationEnd(Animator a) {
                restore();
            }

            private void restore() {
                if (done) return;
                done = true;
                v.setTag(R.id.highlight_animator, null);
                if (tile) {
                    v.setForeground(null);
                } else {
                    Object original = v.getTag(R.id.highlight_background);
                    v.setTag(R.id.highlight_background, null);
                    v.setBackground(original == NONE || !(original instanceof Drawable) ? null : (Drawable) original);
                }
            }
        });
        v.setTag(R.id.highlight_animator, fade);
        fade.start();
    }

    private static final Object NONE = new Object();
}
