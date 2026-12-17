package de.lembergmax.gitmax.widget;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ui.MainActivity;
import de.lembergmax.gitmax.ui.ShortcutActions;

import java.util.ArrayList;
import java.util.List;

/**
 * Baut die Ansicht des Widgets. Alle Texte kommen aus dem Context der App (so gilt ihre Sprache), Farben aus Ressourcen mit
 * Hell- und Dunkelvariante. Tipps öffnen nur Bildschirme oder den Sync-Dialog.
 */
final class WidgetRenderer {

    /** Mehr Zeilen passen nicht sinnvoll in die Übertragung an den Startbildschirm; der Rest wird als Zahl genannt. */
    static final int MAX_ROWS = 40;

    private static final int REQUEST_OPEN = 0;
    private static final int REQUEST_UPDATE_ALL = 1;
    private static final int REQUEST_ROWS = 2;
    private static final long MORE_ROW_ID = Long.MIN_VALUE;
    private static final String SEPARATOR = " · ";

    private WidgetRenderer() {
    }

    @NonNull
    static RemoteViews render(
            @NonNull final Context context,
            @NonNull final WidgetContent content
    ) {
        final RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_repos);
        final PendingIntent openApp = PendingIntent.getActivity(context, REQUEST_OPEN, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        views.setOnClickPendingIntent(R.id.widget_title, openApp);
        views.setTextViewText(R.id.widget_update_all, context.getString(R.string.local_update_all));
        views.setViewVisibility(R.id.widget_update_all, content.setUp() ? View.VISIBLE : View.GONE);
        views.setOnClickPendingIntent(R.id.widget_update_all, PendingIntent.getActivity(context, REQUEST_UPDATE_ALL,
                new Intent(context, MainActivity.class).setAction(ShortcutActions.UPDATE_ALL),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        views.setTextViewText(R.id.widget_empty, context.getString(emptyText(content)));
        views.setOnClickPendingIntent(R.id.widget_empty, openApp);
        views.setEmptyView(R.id.widget_list, R.id.widget_empty);
        // Die Zeilen ergänzen nur Aktion und Pfad; dafür muss die Vorlage veränderlich sein. Ihr Ziel steht fest.
        views.setPendingIntentTemplate(R.id.widget_list, PendingIntent.getActivity(context, REQUEST_ROWS,
                new Intent(context, MainActivity.class), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        views.setRemoteAdapter(R.id.widget_list, rows(context, content.repos()));
        return views;
    }

    @StringRes
    private static int emptyText(
            final WidgetContent content
    ) {
        if (content.hidden()) {
            return R.string.widget_locked;
        }
        return content.setUp() ? R.string.widget_empty : R.string.widget_setup;
    }

    private static RemoteViews.RemoteCollectionItems rows(
            final Context context,
            final List<WidgetRepo> repos
    ) {
        final RemoteViews.RemoteCollectionItems.Builder items = new RemoteViews.RemoteCollectionItems.Builder()
                .setHasStableIds(true)
                .setViewTypeCount(1);
        final int shown = Math.min(repos.size(), MAX_ROWS);
        for (int index = 0; index < shown; index += 1) {
            final WidgetRepo repo = repos.get(index);
            items.addItem(repo.path().hashCode(), row(context, repo));
        }
        if (repos.size() > shown) {
            items.addItem(MORE_ROW_ID, moreRow(context, repos.size() - shown));
        }
        return items.build();
    }

    @NonNull
    static RemoteViews row(
            @NonNull final Context context,
            @NonNull final WidgetRepo repo
    ) {
        final RemoteViews row = new RemoteViews(context.getPackageName(), R.layout.widget_repo_row);
        row.setTextViewText(R.id.widget_row_name, repo.name());
        row.setTextViewText(R.id.widget_row_counts, counts(context, repo));
        row.setContentDescription(R.id.widget_row, description(context, repo));
        row.setContentDescription(R.id.widget_row_sync, context.getString(R.string.sync_title, repo.name()));
        row.setOnClickFillInIntent(R.id.widget_row, repoAction(ShortcutActions.OPEN_REPO, repo));
        row.setOnClickFillInIntent(R.id.widget_row_sync, repoAction(ShortcutActions.SYNC_REPO, repo));
        return row;
    }

    private static RemoteViews moreRow(
            final Context context,
            final int more
    ) {
        final RemoteViews row = new RemoteViews(context.getPackageName(), R.layout.widget_repo_row);
        row.setTextViewText(R.id.widget_row_name,
                context.getResources().getQuantityString(R.plurals.widget_more, more, more));
        row.setViewVisibility(R.id.widget_row_counts, View.GONE);
        row.setViewVisibility(R.id.widget_row_sync, View.GONE);
        row.setOnClickFillInIntent(R.id.widget_row, new Intent().setAction(Intent.ACTION_MAIN));
        return row;
    }

    private static Intent repoAction(
            final String action,
            final WidgetRepo repo
    ) {
        return new Intent().setAction(action).putExtra(ShortcutActions.EXTRA_REPO, repo.path());
    }

    /** Die kurzen Zähler einer Zeile, etwa „Konflikt · 3 geändert · ↑ 1 · ↓ 2“. */
    private static String counts(
            final Context context,
            final WidgetRepo repo
    ) {
        final List<String> parts = new ArrayList<>();
        if (repo.conflicted()) {
            parts.add(context.getString(R.string.widget_conflict));
        }
        if (repo.changed() > 0) {
            parts.add(context.getString(R.string.widget_changed, repo.changed()));
        }
        if (repo.ahead() > 0) {
            parts.add(context.getString(R.string.widget_ahead, repo.ahead()));
        }
        if (repo.behind() > 0) {
            parts.add(context.getString(R.string.widget_behind, repo.behind()));
        }
        return String.join(SEPARATOR, parts);
    }

    /** Für TalkBack: Pfeile allein sagen nicht, was gemeint ist. */
    private static String description(
            final Context context,
            final WidgetRepo repo
    ) {
        final List<String> parts = new ArrayList<>();
        parts.add(repo.name());
        if (repo.conflicted()) {
            parts.add(context.getString(R.string.local_row_conflict));
        }
        if (repo.changed() > 0) {
            parts.add(context.getResources().getQuantityString(R.plurals.local_row_changed, repo.changed(), repo.changed()));
        }
        if (repo.ahead() > 0) {
            parts.add(context.getResources().getQuantityString(R.plurals.local_row_ahead, repo.ahead(), repo.ahead()));
        }
        if (repo.behind() > 0) {
            parts.add(context.getResources().getQuantityString(R.plurals.local_row_behind, repo.behind(), repo.behind()));
        }
        return String.join(", ", parts);
    }
}
