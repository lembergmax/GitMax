package de.lembergmax.gitmax.ui.releases;

import android.content.Context;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.databinding.ItemReleaseAssetBinding;
import de.lembergmax.gitmax.databinding.ItemReleaseHeadBinding;
import de.lembergmax.gitmax.databinding.ItemReleaseHintBinding;
import de.lembergmax.gitmax.databinding.ItemReleaseNotesBinding;
import de.lembergmax.gitmax.domain.DownloadName;
import de.lembergmax.gitmax.domain.model.Release;
import de.lembergmax.gitmax.domain.model.ReleaseAsset;
import de.lembergmax.gitmax.download.DownloadException;
import de.lembergmax.gitmax.download.ReleaseDownloads;
import de.lembergmax.gitmax.ui.common.RelativeTime;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Releases als eine Liste: je Release ein Kopf, seine Beschreibung und seine Dateien. */
final class ReleaseAdapter extends ListAdapter<ReleaseAdapter.Item, RecyclerView.ViewHolder> {

    /** Eine Zeile. */
    sealed interface Item {

        @NonNull
        String id();

        /** Alle Zeilenarten sind Records; der Listenvergleich verlässt sich auf deren {@code equals}. */
        @Override
        boolean equals(Object other);

        @Override
        int hashCode();

        record Head(
                @NonNull String id,
                @NonNull Release release
        ) implements Item {
        }

        record Notes(
                @NonNull String id,
                @NonNull String text,
                boolean expanded
        ) implements Item {
        }

        /**
         * @param externalHost Server der Datei, wenn es nicht der des Repos ist, sonst leer
         * @param status       Stand des Downloads, {@code null} solange keiner angestoßen ist
         */
        record File(
                @NonNull String id,
                @NonNull ReleaseAsset asset,
                @NonNull String externalHost,
                @Nullable ReleaseDownloads.Status status
        ) implements Item {
        }

        record Hint(
                @NonNull String id,
                @NonNull String text
        ) implements Item {
        }
    }

    /** Was sich in der Liste antippen lässt. */
    interface Listener {

        void onToggleNotes(
                @NonNull String id
        );

        void onDownload(
                @NonNull Item.File file,
                boolean allowMetered
        );

        void onCancel(
                @NonNull String key
        );

        void onCopyChecksum(
                @NonNull String sha256
        );
    }

    private static final int TYPE_HEAD = 0;
    private static final int TYPE_NOTES = 1;
    private static final int TYPE_FILE = 2;
    private static final int TYPE_HINT = 3;
    private static final int COLLAPSED_LINES = 6;
    /** Ab dieser Länge oder Zeilenzahl ist eine Beschreibung zunächst eingeklappt. */
    private static final int COLLAPSIBLE_CHARS = 200;
    private static final int PERCENT = 100;

    private static final DiffUtil.ItemCallback<Item> DIFF = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(
                @NonNull final Item oldItem,
                @NonNull final Item newItem
        ) {
            return oldItem.getClass() == newItem.getClass() && oldItem.id().equals(newItem.id());
        }

        @Override
        public boolean areContentsTheSame(
                @NonNull final Item oldItem,
                @NonNull final Item newItem
        ) {
            return oldItem.equals(newItem);
        }
    };

    private final Listener listener;

    ReleaseAdapter(
            @NonNull final Listener listener
    ) {
        super(DIFF);
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    @Override
    public int getItemViewType(
            final int position
    ) {
        final Item item = getItem(position);
        if (item instanceof Item.Head) {
            return TYPE_HEAD;
        }
        if (item instanceof Item.Notes) {
            return TYPE_NOTES;
        }
        return item instanceof Item.File ? TYPE_FILE : TYPE_HINT;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(
            @NonNull final ViewGroup parent,
            final int viewType
    ) {
        final LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        switch (viewType) {
            case TYPE_HEAD:
                return new HeadHolder(ItemReleaseHeadBinding.inflate(inflater, parent, false));
            case TYPE_NOTES:
                return new NotesHolder(ItemReleaseNotesBinding.inflate(inflater, parent, false));
            case TYPE_FILE:
                return new FileHolder(ItemReleaseAssetBinding.inflate(inflater, parent, false));
            default:
                return new HintHolder(ItemReleaseHintBinding.inflate(inflater, parent, false));
        }
    }

    @Override
    public void onBindViewHolder(
            @NonNull final RecyclerView.ViewHolder holder,
            final int position
    ) {
        final Item item = getItem(position);
        if (item instanceof Item.Head head) {
            ((HeadHolder) holder).bind(head.release());
        } else if (item instanceof Item.Notes notes) {
            ((NotesHolder) holder).bind(notes, listener);
        } else if (item instanceof Item.File file) {
            ((FileHolder) holder).bind(file, listener);
        } else {
            ((HintHolder) holder).binding.hint.setText(((Item.Hint) item).text());
        }
    }

    private static final class HeadHolder extends RecyclerView.ViewHolder {

        private final ItemReleaseHeadBinding binding;

        private HeadHolder(
                final ItemReleaseHeadBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }

        private void bind(
                final Release release
        ) {
            final Context context = binding.getRoot().getContext();
            binding.title.setText(DownloadName.visible(release.title()));
            final List<String> facts = new ArrayList<>();
            if (!release.tag().isEmpty()) {
                facts.add(DownloadName.visible(release.tag()));
            }
            if (release.publishedMillis() > 0L) {
                facts.add(RelativeTime.format(context, release.publishedMillis(), System.currentTimeMillis()));
            }
            if (release.draft()) {
                facts.add(context.getString(R.string.release_draft));
            }
            if (release.prerelease()) {
                facts.add(context.getString(R.string.release_prerelease));
            }
            if (release.upcoming()) {
                facts.add(context.getString(R.string.release_upcoming));
            }
            binding.meta.setText(String.join(" · ", facts));
        }
    }

    private static final class NotesHolder extends RecyclerView.ViewHolder {

        private final ItemReleaseNotesBinding binding;

        private NotesHolder(
                final ItemReleaseNotesBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }

        private void bind(
                final Item.Notes notes,
                final Listener listener
        ) {
            final boolean collapsible = notes.text().length() > COLLAPSIBLE_CHARS
                    || notes.text().lines().count() > COLLAPSED_LINES;
            binding.notes.setText(notes.text());
            binding.notes.setMaxLines(collapsible && !notes.expanded() ? COLLAPSED_LINES : Integer.MAX_VALUE);
            binding.toggle.setVisibility(collapsible ? View.VISIBLE : View.GONE);
            binding.toggle.setText(notes.expanded() ? R.string.release_notes_less : R.string.release_notes_more);
            binding.toggle.setOnClickListener(button -> listener.onToggleNotes(notes.id()));
        }
    }

    private static final class FileHolder extends RecyclerView.ViewHolder {

        private final ItemReleaseAssetBinding binding;

        private FileHolder(
                final ItemReleaseAssetBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }

        private void bind(
                final Item.File file,
                final Listener listener
        ) {
            final Context context = binding.getRoot().getContext();
            final ReleaseAsset asset = file.asset();
            final String fileName = DownloadName.clean(asset.fileName());
            final String label = asset.label().isEmpty() ? fileName : DownloadName.visible(asset.label());
            binding.name.setText(label);
            final List<String> facts = new ArrayList<>();
            if (!label.equals(fileName)) {
                facts.add(fileName);
            }
            facts.add(asset.size() < 0
                    ? context.getString(R.string.release_size_unknown)
                    : Formatter.formatShortFileSize(context, asset.size()));
            if (!file.externalHost().isEmpty()) {
                facts.add(context.getString(R.string.release_external_host, file.externalHost()));
            }
            binding.info.setText(String.join(" · ", facts));
            final ReleaseDownloads.Status status = file.status();
            showButton(context, file, label, listener);
            showProgress(status);
            showState(context, status);
            showResult(context, file, listener);
        }

        /** Lädt, oder bricht den wartenden bzw. laufenden Download ab. */
        private void showButton(
                final Context context,
                final Item.File file,
                final String label,
                final Listener listener
        ) {
            final boolean active = file.status() != null && !file.status().phase().isFinished();
            binding.download.setImageResource(active ? R.drawable.ic_close : R.drawable.ic_download);
            binding.download.setContentDescription(context.getString(
                    active ? R.string.release_cancel_download : R.string.release_download, label));
            binding.download.setOnClickListener(button -> {
                if (active) {
                    listener.onCancel(file.id());
                } else {
                    listener.onDownload(file, false);
                }
            });
        }

        private void showProgress(
                final ReleaseDownloads.Status status
        ) {
            if (status == null || status.phase().isFinished()) {
                binding.progress.setVisibility(View.GONE);
                return;
            }
            final boolean unknown = status.phase() == ReleaseDownloads.Phase.QUEUED || status.total() <= 0L;
            if (unknown != binding.progress.isIndeterminate()) {
                // Material wechselt die Art nur bei unsichtbarem Balken.
                binding.progress.setVisibility(View.GONE);
                binding.progress.setIndeterminate(unknown);
            }
            if (!unknown) {
                binding.progress.setProgressCompat((int) Math.min(PERCENT, status.done() * PERCENT / status.total()), false);
            }
            binding.progress.setVisibility(View.VISIBLE);
        }

        private void showState(
                final Context context,
                final ReleaseDownloads.Status status
        ) {
            binding.state.setVisibility(status == null ? View.GONE : View.VISIBLE);
            if (status != null) {
                binding.state.setText(describe(context, status));
            }
        }

        /** Prüfsumme nach dem Speichern, „Trotzdem laden“ nach „Nur im WLAN“. */
        private void showResult(
                final Context context,
                final Item.File file,
                final Listener listener
        ) {
            final ReleaseDownloads.Status status = file.status();
            final boolean saved = status != null && status.phase() == ReleaseDownloads.Phase.DONE;
            final boolean metered = status != null && status.failure() == DownloadException.Kind.METERED;
            binding.checksum.setVisibility(saved ? View.VISIBLE : View.GONE);
            if (saved) {
                binding.checksum.setText(status.sha256());
            }
            binding.action.setVisibility(saved || metered ? View.VISIBLE : View.GONE);
            if (saved) {
                binding.action.setText(R.string.release_checksum_copy);
                binding.action.setOnClickListener(button -> listener.onCopyChecksum(status.sha256()));
            } else if (metered) {
                binding.action.setText(context.getString(R.string.release_load_anyway));
                binding.action.setOnClickListener(button -> listener.onDownload(file, true));
            }
        }

        private static String describe(
                final Context context,
                final ReleaseDownloads.Status status
        ) {
            switch (status.phase()) {
                case QUEUED:
                    return context.getString(R.string.release_waiting);
                case RUNNING:
                    final String done = Formatter.formatShortFileSize(context, status.done());
                    return status.total() > 0L
                            ? context.getString(R.string.release_progress_of, done,
                            Formatter.formatShortFileSize(context, status.total()))
                            : context.getString(R.string.release_progress_loaded, done);
                case DONE:
                    return context.getString(R.string.release_saved, status.name()) + "\n" + context.getString(
                            status.verified() ? R.string.release_checksum_ok : R.string.release_checksum_unknown);
                case CANCELLED:
                    return context.getString(R.string.release_cancelled);
                case FAILED:
                default:
                    return context.getString(ReleaseTexts.failure(status.failure()));
            }
        }
    }

    private static final class HintHolder extends RecyclerView.ViewHolder {

        private final ItemReleaseHintBinding binding;

        private HintHolder(
                final ItemReleaseHintBinding binding
        ) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
