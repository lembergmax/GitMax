package de.lembergmax.gitmax.ui.advanced;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.TextInputLayout;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.ui.FreshViewModels;
import de.lembergmax.gitmax.ui.Screens;
import de.lembergmax.gitmax.ui.Taps;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** Der Eingabedialog aus einer Beschreibung: geheime Felder, Pflichtfelder und Schalter. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class PromptDialogTest {

    @Rule
    public final FreshViewModels freshViewModels = new FreshViewModels();

    @Test
    public void aSecretFieldIsHiddenAndTheInputsComeBackInOrder() {
        final List<ListSource.Values> received = new ArrayList<>();
        final Bundle arguments = new Bundle();
        arguments.putString(AdvancedFragment.ARG_DIRECTORY, "/repos/projekt");

        Screens.launch(AdvancedFragment.class, arguments).onFragment(fragment -> {
            PromptDialog.show(fragment.requireContext(), fragment.getLayoutInflater(), new ListSource.Prompt(
                    R.string.commit_branch_here, R.string.files_create,
                    List.of(new ListSource.Field(R.string.branches_name_hint, "vorbelegt", false, true),
                            new ListSource.Field(R.string.tags_message_hint, "", false, false, true),
                            new ListSource.Field(R.string.tags_message_hint, "", true, false)),
                    List.of(new ListSource.Toggle(R.string.branches_checkout_toggle, false))), received::add);
            final AlertDialog dialog = Taps.dialog();
            final List<EditText> fields = Taps.fields(dialog);
            final EditText secret = fields.get(1);

            assertEquals("vorbelegt".length(), fields.get(0).getSelectionStart());
            assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, secret.getInputType() & InputType.TYPE_MASK_VARIATION);
            assertEquals(TextInputLayout.END_ICON_PASSWORD_TOGGLE,
                    ((TextInputLayout) secret.getParent().getParent()).getEndIconMode());
            assertTrue((fields.get(2).getInputType() & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0);
            assertFalse(Taps.switches(dialog).get(0).isChecked());

            secret.setText("geheim");
            fields.get(2).setText("a\nb");
            Taps.switches(dialog).get(0).setChecked(true);
            Taps.confirm(dialog);

            assertFalse(dialog.isShowing());
        });

        assertEquals(1, received.size());
        assertNotNull(received.get(0));
        assertEquals(List.of("vorbelegt", "geheim", "a\nb"), received.get(0).fields());
        assertEquals(List.of(true), received.get(0).toggles());
    }
}
