package de.lembergmax.gitmax.ui;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Hilfen für Dialoge, Menüs, Meldungen und Listenzeilen in Oberflächen-Tests. */
public final class Widgets {

    private static final long SNACKBAR_WAIT_MS = 10_000L;

    private Widgets() {
    }

    /** Der zuletzt geöffnete Dialog. */
    public static AlertDialog dialog() {
        ShadowLooper.idleMainLooper();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    public static void click(
            final AlertDialog dialog,
            final int button
    ) {
        dialog.getButton(button).performClick();
        ShadowLooper.idleMainLooper();
    }

    public static void confirm(
            final AlertDialog dialog
    ) {
        click(dialog, DialogInterface.BUTTON_POSITIVE);
    }

    public static void cancel(
            final AlertDialog dialog
    ) {
        click(dialog, DialogInterface.BUTTON_NEGATIVE);
    }

    public static String title(
            final AlertDialog dialog
    ) {
        return ((TextView) dialog.findViewById(androidx.appcompat.R.id.alertTitle)).getText().toString();
    }

    public static String message(
            final AlertDialog dialog
    ) {
        return ((TextView) dialog.findViewById(android.R.id.message)).getText().toString();
    }

    /** Wartet auf genau diese Meldung am unteren Rand; frühere Meldungen blendet die Testuhr weg. */
    public static void awaitSnackbar(
            final Activity activity,
            final String expected
    ) {
        final long deadline = System.currentTimeMillis() + SNACKBAR_WAIT_MS;
        String shown = "";
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            final TextView message = activity.findViewById(com.google.android.material.R.id.snackbar_text);
            if (message != null) {
                shown = message.getText().toString();
                if (shown.equals(expected)) {
                    return;
                }
            }
            sleep();
        }
        throw new AssertionError("Erwartet war die Meldung „" + expected + "“, zuletzt stand dort „" + shown + "“");
    }

    /** Die Einträge des offenen Zeilenmenüs. */
    public static List<String> menuTitles(
            final Application app
    ) {
        final ListView menu = openMenu(app);
        final List<String> titles = new ArrayList<>();
        for (int index = 0; index < menu.getAdapter().getCount(); index += 1) {
            titles.add(((MenuItem) menu.getAdapter().getItem(index)).getTitle().toString());
        }
        return titles;
    }

    /** Tippt im offenen Zeilenmenü auf den Eintrag mit diesem Text. */
    public static void chooseFromMenu(
            final Application app,
            final String title
    ) {
        final int position = menuTitles(app).indexOf(title);
        if (position < 0) {
            throw new AssertionError("Kein Menüeintrag „" + title + "“ in " + menuTitles(app));
        }
        final ListView menu = openMenu(app);
        menu.performItemClick(menu.getChildAt(position), position, menu.getAdapter().getItemId(position));
        ShadowLooper.idleMainLooper();
    }

    /** Die Zeile der Liste, nachdem sie gezeichnet wurde; {@code null}, solange es sie nicht gibt. */
    public static View row(
            final RecyclerView list,
            final int position
    ) {
        ShadowLooper.idleMainLooper();
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        final RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView;
    }

    public static String text(
            final View view,
            final int id
    ) {
        return ((TextView) view.findViewById(id)).getText().toString();
    }

    private static ListView openMenu(
            final Application app
    ) {
        ShadowLooper.idleMainLooper();
        final PopupWindow popup = shadowOf(app).getLatestPopupWindow();
        if (popup == null) {
            throw new AssertionError("Es ist kein Menü offen");
        }
        final ListView menu = findList(popup.getContentView());
        menu.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        menu.layout(0, 0, 1080, 2000);
        return menu;
    }

    private static ListView findList(
            final View view
    ) {
        if (view instanceof ListView list) {
            return list;
        }
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index += 1) {
                final ListView found = findList(group.getChildAt(index));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void sleep() {
        try {
            Thread.sleep(10L);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
