package de.lembergmax.gitmax.ui.discover;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.PopupWindow;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.RunsOnRobolectric;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.domain.model.RemoteRepo;

import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

/** Prüft den Weg zu den Releases über das Menü einer Zeile in „Entdecken“. */
@Category(RunsOnRobolectric.class)
@RunWith(AndroidJUnit4.class)
@Config(sdk = 35)
public final class RemoteRepoRowMenuTest {

    @Test
    public void theMenuOfARowOpensItsReleasesWithoutCloningOrSelecting() {
        final Application app = ApplicationProvider.getApplicationContext();
        final DiscoverViewModel.Row row = new DiscoverViewModel.Row(new RemoteRepo("konto", "7", "app", "max/app", "",
                false, false, false, "main", "https://github.com/max/app.git", "", "", 0L), ProviderType.GITHUB, false, false);
        final List<String> events = new ArrayList<>();
        final RemoteRepoAdapter.Listener listener = listenerInto(events);
        final RemoteRepoAdapter adapter = new RemoteRepoAdapter(listener);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            final Activity activity = controller.get();
            activity.setTheme(R.style.Theme_GitMax);
            controller.setup();
            final FrameLayout parent = new FrameLayout(activity);
            activity.setContentView(parent);
            final RemoteRepoAdapter.Holder holder = adapter.onCreateViewHolder(parent, 0);
            holder.bind(row, listener, false);
            parent.addView(holder.itemView);

            final View more = holder.itemView.findViewById(R.id.more);
            assertEquals(activity.getString(R.string.discover_row_more, "app"), more.getContentDescription().toString());
            more.performClick();
            ShadowLooper.idleMainLooper();
            final PopupWindow popup = shadowOf(app).getLatestPopupWindow();
            assertNotNull(popup);
            final ListView menu = findList(popup.getContentView());
            menu.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
            menu.layout(0, 0, 1080, 2000);
            menu.performItemClick(menu.getChildAt(0), 0, menu.getAdapter().getItemId(0));
            ShadowLooper.idleMainLooper();

            assertEquals(List.of("releases max/app"), events);
        }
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

    private static RemoteRepoAdapter.Listener listenerInto(
            final List<String> events
    ) {
        return new RemoteRepoAdapter.Listener() {
            @Override
            public void onClick(
                    final DiscoverViewModel.Row clicked
            ) {
                events.add("click");
            }

            @Override
            public void onLongClick(
                    final DiscoverViewModel.Row clicked
            ) {
                events.add("long");
            }

            @Override
            public void onReleases(
                    final DiscoverViewModel.Row clicked
            ) {
                events.add("releases " + clicked.repo().fullPath());
            }
        };
    }
}
