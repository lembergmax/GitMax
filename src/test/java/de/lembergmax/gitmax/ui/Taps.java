package de.lembergmax.gitmax.ui;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Dialog;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import de.lembergmax.gitmax.R;

import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Bedienung in Oberflächen-Tests: Zeilen einer Liste, Zeilenmenüs, Dialoge und Meldungen. */
public final class Taps {

    private static final int WIDTH = 1080;
    private static final int HEIGHT = 8000;

    private Taps() {
    }

    /** Was ein Test mit dem gestarteten Bildschirm tut; darf die geprüften Ausnahmen der Git-Hilfen werfen. */
    @FunctionalInterface
    public interface Screen {

        void test(
                Fragment fragment,
                View root
        ) throws Exception;
    }

    /** Führt {@code screen} in {@code onFragment} aus, das keine geprüften Ausnahmen zulässt. */
    public static void run(
            final Screen screen,
            final Fragment fragment,
            final View root
    ) {
        try {
            screen.test(fragment, root);
        } catch (final RuntimeException unchecked) {
            throw unchecked;
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }
    }

    /** Die Zeilen der Liste, nachdem sie gezeichnet wurden. */
    public static List<View> items(
            final View root,
            final int listId
    ) {
        ShadowLooper.idleMainLooper();
        final RecyclerView list = root.findViewById(listId);
        list.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, WIDTH, HEIGHT);
        final List<View> items = new ArrayList<>();
        final int count = list.getAdapter() == null ? 0 : list.getAdapter().getItemCount();
        for (int position = 0; position < count; position += 1) {
            final RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
            if (holder != null) {
                items.add(holder.itemView);
            }
        }
        return items;
    }

    /** Die erste Zeile, deren Textfeld {@code textId} genau {@code text} zeigt, oder {@code null}. */
    public static View item(
            final View root,
            final int listId,
            final int textId,
            final String text
    ) {
        for (final View item : items(root, listId)) {
            final TextView view = item.findViewById(textId);
            if (view != null && view.getText().toString().equals(text)) {
                return item;
            }
        }
        return null;
    }

    public static String text(
            final View view,
            final int id
    ) {
        return ((TextView) view.findViewById(id)).getText().toString();
    }

    /** Die Beschriftungen des zuletzt geöffneten Zeilenmenüs. */
    public static List<String> menuLabels() {
        final ListView menu = openMenu();
        final List<String> labels = new ArrayList<>();
        for (int index = 0; index < menu.getAdapter().getCount(); index += 1) {
            labels.add(String.valueOf(((MenuItem) menu.getAdapter().getItem(index)).getTitle()));
        }
        return labels;
    }

    /** Wählt im zuletzt geöffneten Zeilenmenü den Eintrag mit dieser Beschriftung. */
    public static void choose(
            final String label
    ) {
        final ListView menu = openMenu();
        final int index = menuLabels().indexOf(label);
        assertTrue("Kein Eintrag „" + label + "“ in " + menuLabels(), index >= 0);
        menu.performItemClick(menu.getChildAt(index), index, menu.getAdapter().getItemId(index));
        ShadowLooper.idleMainLooper();
    }

    /** Der zuletzt gezeigte Dialog; er muss offen sein. */
    public static AlertDialog dialog() {
        ShadowLooper.idleMainLooper();
        final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull("Kein Dialog geöffnet", dialog);
        assertTrue("Der Dialog ist schon geschlossen", dialog.isShowing());
        return dialog;
    }

    /** Wartet, bis ein offener Dialog mit diesem Titel da ist (etwa eine Rückfrage nach einer Arbeit im Hintergrund). */
    public static AlertDialog awaitDialog(
            final String title
    ) {
        Screens.await(() -> {
            final Dialog latest = ShadowDialog.getLatestDialog();
            return latest instanceof AlertDialog alert && alert.isShowing() && title(alert).equals(title);
        });
        return dialog();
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

    public static void press(
            final AlertDialog dialog,
            final int button
    ) {
        dialog.getButton(button).performClick();
        ShadowLooper.idleMainLooper();
    }

    public static void confirm(
            final AlertDialog dialog
    ) {
        press(dialog, AlertDialog.BUTTON_POSITIVE);
    }

    public static void cancel(
            final AlertDialog dialog
    ) {
        press(dialog, AlertDialog.BUTTON_NEGATIVE);
    }

    /** Wählt in einem Dialog mit Einfachauswahl den Eintrag an dieser Stelle. */
    public static void pick(
            final AlertDialog dialog,
            final int position
    ) {
        final ListView list = dialog.getListView();
        list.performItemClick(list.getChildAt(position), position, position);
        ShadowLooper.idleMainLooper();
    }

    /** Die Eingabefelder eines Eingabedialogs, von oben nach unten. */
    public static List<EditText> fields(
            final AlertDialog dialog
    ) {
        final List<EditText> found = new ArrayList<>();
        collect(dialog.findViewById(R.id.container), EditText.class, found);
        return found;
    }

    /** Die Schalter eines Eingabedialogs, von oben nach unten. */
    public static List<CompoundButton> switches(
            final AlertDialog dialog
    ) {
        final List<CompoundButton> found = new ArrayList<>();
        collect(dialog.findViewById(R.id.container), CompoundButton.class, found);
        return found;
    }

    /** Wartet, bis die Meldung am unteren Rand genau diesen Text zeigt. */
    public static void awaitSnackbar(
            final Fragment fragment,
            final String text
    ) {
        Screens.await(() -> {
            // Ein Wechsel von der vorigen zur neuen Meldung ist animiert: Die Uhr muss dafür weiterlaufen.
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
            return snackbar(fragment, text) != null;
        });
    }

    /** Tippt auf die Aktion der Meldung mit diesem Text. */
    public static void snackbarAction(
            final Fragment fragment,
            final String text
    ) {
        awaitSnackbar(fragment, text);
        final View message = snackbar(fragment, text);
        final View bar = (View) message.getParent();
        bar.findViewById(com.google.android.material.R.id.snackbar_action).performClick();
        ShadowLooper.idleMainLooper();
    }

    private static View snackbar(
            final Fragment fragment,
            final String text
    ) {
        final List<TextView> texts = new ArrayList<>();
        collect(fragment.requireActivity().getWindow().getDecorView(), TextView.class, texts);
        for (final TextView view : texts) {
            if (view.getId() == com.google.android.material.R.id.snackbar_text && view.getText().toString().equals(text)) {
                return view;
            }
        }
        return null;
    }

    private static ListView openMenu() {
        ShadowLooper.idleMainLooper();
        final Application app = ApplicationProvider.getApplicationContext();
        final PopupWindow popup = shadowOf(app).getLatestPopupWindow();
        assertNotNull("Kein Menü geöffnet", popup);
        assertTrue("Das Menü ist schon geschlossen", popup.isShowing());
        final List<ListView> lists = new ArrayList<>();
        collect(popup.getContentView(), ListView.class, lists);
        final ListView menu = lists.get(0);
        menu.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        menu.layout(0, 0, WIDTH, HEIGHT);
        return menu;
    }

    private static <T extends View> void collect(
            final View view,
            final Class<T> type,
            final List<T> found
    ) {
        if (type.isInstance(view)) {
            found.add(type.cast(view));
        }
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index += 1) {
                collect(group.getChildAt(index), type, found);
            }
        }
    }
}
