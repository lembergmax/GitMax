package de.lembergmax.gitmax.ui.viewer;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.Spannable;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.text.method.KeyListener;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.databinding.DialogNewFolderBinding;
import de.lembergmax.gitmax.databinding.FragmentFileViewerBinding;
import de.lembergmax.gitmax.domain.GitLfs;
import de.lembergmax.gitmax.domain.markdown.MarkdownLink;
import de.lembergmax.gitmax.domain.markdown.MarkdownParser;
import de.lembergmax.gitmax.domain.syntax.SyntaxLanguage;
import de.lembergmax.gitmax.storage.RepoFiles;
import de.lembergmax.gitmax.storage.SharedPreferencesKeyValueStore;
import de.lembergmax.gitmax.storage.TextFileIo;
import de.lembergmax.gitmax.ui.advanced.HistoryFragment;
import de.lembergmax.gitmax.ui.common.Event;
import de.lembergmax.gitmax.ui.common.ExternalFiles;
import de.lembergmax.gitmax.ui.common.InsetsPadding;
import de.lembergmax.gitmax.ui.common.Motion;
import de.lembergmax.gitmax.ui.common.Toolbars;
import de.lembergmax.gitmax.ui.repo.RepoDetailFragment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zeigt eine Datei und bearbeitet sie: Text mit Zeilennummern, Suchen und Ersetzen, Zeilensprung,
 * Zeilenumbruch, Bild-Vorschau und Hinweise für Binär- und zu große Dateien. Markdown-Dateien zeigt er
 * wahlweise als Vorschau oder als Quelltext; bearbeitet wird immer der Quelltext.
 */
public final class FileViewerFragment extends Fragment {

    /** Pfad des Repos. */
    public static final String ARG_DIRECTORY = "directory";

    /** Pfad der Datei im Repo, relativ und mit {@code /}. */
    public static final String ARG_PATH = "path";

    /** {@code true}: die Datei sofort zum Bearbeiten öffnen (sofern sie sich bearbeiten lässt). */
    public static final String ARG_EDIT = "edit";

    /** Zeilennummer (ab 1), an der die Datei beim Öffnen steht. */
    public static final String ARG_LINE = "line";

    private static final String STATE_FILE = "gitmax_state";
    private static final String KEY_WRAP = "viewer.wrap";
    private static final String KEY_PREVIEW = "viewer.markdown.preview";
    private static final String STATE_EDITING = "editing";
    private static final String STATE_DIRTY = "dirty";
    private static final String STATE_SOURCE_FORCED = "sourceForced";
    private static final int MAX_MATCHES = 5000;
    private static final String[] KEYS = {"⇥", "(", ")", "[", "]", "{", "}", "<", ">", "\"", "'", ";", ":", "=", "/", "\\", "-", "_", "#"};

    private FragmentFileViewerBinding binding;
    private FileViewerViewModel viewModel;
    private OnBackPressedCallback leaveGuard;
    private KeyListener editKeyListener;
    private HorizontalScrollView horizontalHolder;
    private SharedPreferencesKeyValueStore preferences;

    private boolean editing;
    private boolean dirty;
    private boolean wrap = true;
    private boolean textShown;
    private boolean readOnlyHintVisible;
    private boolean suppressDirty;
    private boolean openInEditMode;
    /** Noch anzuspringende Zeile; 0, sobald erledigt. */
    private int openAtLine;
    private boolean previewWanted = true;
    /** Beim Sprung zu einer Zeile gilt der Quelltext, ohne die gemerkte Wahl zu ändern. */
    private boolean sourceForced;
    private SyntaxController syntax;
    private MarkdownAdapter preview;
    private AlertDialog linkDialog;

    private final List<Integer> matches = new ArrayList<>();
    private int currentMatch = -1;

    public FileViewerFragment() {
        super(R.layout.fragment_file_viewer);
    }

    @Override
    public void onCreate(
            @Nullable final Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);
        setEnterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReturnTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
        setExitTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, true));
        setReenterTransition(Motion.sharedAxis(requireContext(), MaterialSharedAxis.X, false));
        if (savedInstanceState != null) {
            editing = savedInstanceState.getBoolean(STATE_EDITING);
            dirty = savedInstanceState.getBoolean(STATE_DIRTY);
            sourceForced = savedInstanceState.getBoolean(STATE_SOURCE_FORCED);
        } else {
            openInEditMode = requireArguments().getBoolean(ARG_EDIT);
            openAtLine = requireArguments().getInt(ARG_LINE);
            sourceForced = openAtLine > 0;
        }
    }

    @Override
    public void onSaveInstanceState(
            @NonNull final Bundle outState
    ) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_EDITING, editing);
        outState.putBoolean(STATE_DIRTY, dirty);
        outState.putBoolean(STATE_SOURCE_FORCED, sourceForced);
    }

    @Override
    public void onViewCreated(
            @NonNull final View view,
            @Nullable final Bundle savedInstanceState
    ) {
        super.onViewCreated(view, savedInstanceState);
        // Die Fragment-Instanz überlebt ihre View (Zurück aus Blame): Text und Suche gehören zur neuen View.
        textShown = false;
        matches.clear();
        currentMatch = -1;
        binding = FragmentFileViewerBinding.bind(view);
        viewModel = new ViewModelProvider(this).get(FileViewerViewModel.class);
        preferences = new SharedPreferencesKeyValueStore(requireContext(), STATE_FILE);
        wrap = !"0".equals(preferences.get(KEY_WRAP).orElse("1"));
        previewWanted = !sourceForced && !"0".equals(preferences.get(KEY_PREVIEW).orElse("1"));
        final String directory = requireArguments().getString(ARG_DIRECTORY);
        final String path = requireArguments().getString(ARG_PATH);
        if (directory == null || path == null) {
            throw new IllegalStateException("No file passed");
        }
        viewModel.init(directory, path);
        syntax = new SyntaxController(binding.code, binding.textScroll, ServiceLocator.from(requireContext()).io(),
                SyntaxColors.load(requireContext()));
        syntax.setLanguage(SyntaxLanguage.forFileName(viewModel.file().getName()));
        binding.textScroll.setOnScrollChangeListener((NestedScrollView.OnScrollChangeListener) (scrolled, x, y, oldX, oldY) ->
                syntax.viewChanged());

        Toolbars.setupBack(this, binding.toolbar);
        binding.toolbar.setNavigationOnClickListener(button -> requireActivity().getOnBackPressedDispatcher().onBackPressed());
        binding.toolbar.setTitle(viewModel.file().getName());
        binding.toolbar.setOnMenuItemClickListener(this::onMenuItem);

        editKeyListener = binding.code.getKeyListener();
        horizontalHolder = new HorizontalScrollView(requireContext());
        horizontalHolder.setFillViewport(true);
        horizontalHolder.setHorizontalScrollBarEnabled(false);
        applyWrap();
        setupAutoIndent();
        setupFind();
        setupPreview();
        buildKeyBar();
        InsetsPadding.apply(binding.keyBar, false, true, false);

        leaveGuard = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                confirmLeave();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), leaveGuard);

        viewModel.state().observe(getViewLifecycleOwner(), this::render);
        viewModel.preview().observe(getViewLifecycleOwner(), ready -> refreshMode());
        viewModel.saveResults().observe(getViewLifecycleOwner(), this::onSaveResult);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (root, insets) -> {
            final boolean keyboard = insets.isVisible(WindowInsetsCompat.Type.ime());
            binding.keyBar.setVisibility(editing && keyboard ? View.VISIBLE : View.GONE);
            return insets;
        });
    }

    @Override
    public void onDestroyView() {
        syntax.stop();
        if (linkDialog != null) {
            linkDialog.dismiss();
            linkDialog = null;
        }
        preview = null;
        // Ungespeicherte Eingaben überstehen die Drehung des Bildschirms im ViewModel.
        viewModel.keepDraft(editing && dirty ? String.valueOf(binding.code.getText()) : null);
        binding = null;
        super.onDestroyView();
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Zeichnen                                                                                   */
    /* ------------------------------------------------------------------------------------------ */

    private void render(
            @NonNull final FileViewerViewModel.UiState state
    ) {
        binding.image.setVisibility(state.content() == FileViewerViewModel.Content.IMAGE ? View.VISIBLE : View.GONE);
        binding.info.setVisibility(isInfo(state.content()) ? View.VISIBLE : View.GONE);

        switch (state.content()) {
            case TEXT:
                showText(state);
                break;
            case IMAGE:
                binding.image.setImageBitmap(state.image());
                binding.toolbar.setSubtitle(Formatter.formatShortFileSize(requireContext(), state.size()));
                break;
            case BINARY:
                showInfo(R.drawable.ic_description, R.string.viewer_binary_title,
                        getString(R.string.viewer_binary_body, Formatter.formatShortFileSize(requireContext(), state.size())), 0, null);
                break;
            case NOT_UTF8:
                showInfo(R.drawable.ic_description, R.string.viewer_not_utf8_title, getString(R.string.viewer_not_utf8_body), 0, null);
                break;
            case TOO_LARGE:
                showTooLarge(state.size());
                break;
            case ERROR:
                showInfo(R.drawable.ic_error, R.string.files_error_not_found, "", 0, null);
                break;
            case LOADING:
            default:
                break;
        }
        showMode(state);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Markdown-Vorschau                                                                          */
    /* ------------------------------------------------------------------------------------------ */

    private void setupPreview() {
        preview = new MarkdownAdapter(requireContext(), this::openLink);
        binding.preview.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.preview.setAdapter(preview);
        binding.preview.addItemDecoration(preview.quoteBars());
        binding.preview.setItemAnimator(null);
        binding.mode.addOnButtonCheckedListener((group, checkedId, checked) -> {
            final boolean wanted = checkedId == R.id.mode_preview;
            // Auch das Setzen des Knopfs beim Zeichnen meldet sich hier; nur eine neue Wahl zählt.
            if (checked && wanted != previewWanted) {
                previewWanted = wanted;
                sourceForced = false;
                preferences.put(KEY_PREVIEW, wanted ? "1" : "0");
                refreshMode();
            }
        });
    }

    private void refreshMode() {
        final FileViewerViewModel.UiState state = viewModel.state().getValue();
        if (state != null) {
            showMode(state);
        }
    }

    /** Vorschau oder Quelltext, samt Umschalter, Ladeanzeige, Hinweis und Menü. */
    private void showMode(
            @NonNull final FileViewerViewModel.UiState state
    ) {
        final boolean isText = state.content() == FileViewerViewModel.Content.TEXT;
        final boolean available = hasPreview(state);
        final boolean shown = showsPreview(state);
        binding.mode.setVisibility(available && !editing ? View.VISIBLE : View.GONE);
        binding.mode.check(previewWanted ? R.id.mode_preview : R.id.mode_source);
        binding.textScroll.setVisibility(isText && !shown ? View.VISIBLE : View.GONE);
        binding.preview.setVisibility(shown ? View.VISIBLE : View.GONE);
        boolean waiting = state.content() == FileViewerViewModel.Content.LOADING;
        if (shown) {
            if (binding.findBar.getVisibility() == View.VISIBLE) {
                toggleFindBar(false);
            }
            final String source = state.text().text();
            viewModel.requestPreview(source);
            final FileViewerViewModel.Preview ready = viewModel.preview().getValue();
            if (ready != null) {
                // Nach dem Speichern bleibt die alte Vorschau stehen, bis die neue fertig ist.
                ready.blocks().ifPresent(preview::submit);
            }
            waiting = ready == null || !ready.source().equals(source);
        } else if (isText) {
            syntax.viewChanged();
        }
        binding.progress.setVisibility(waiting ? View.VISIBLE : View.INVISIBLE);
        showPreviewHint(state);
        updateMenu(state);
    }

    private boolean showsPreview(
            @NonNull final FileViewerViewModel.UiState state
    ) {
        return previewWanted && !editing && hasPreview(state);
    }

    /** {@code true}, wenn sich für den gezeigten Text eine Vorschau bauen lässt. */
    private boolean hasPreview(
            @NonNull final FileViewerViewModel.UiState state
    ) {
        final TextFileIo.Result text = state.text();
        return state.content() == FileViewerViewModel.Content.TEXT && text != null
                && MarkdownParser.isMarkdownFile(viewModel.file().getName())
                && text.text().length() <= MarkdownParser.MAX_CHARS
                && GitLfs.parsePointer(text.text()).isEmpty()
                && !previewFailed(text.text());
    }

    private boolean previewFailed(
            @NonNull final String source
    ) {
        final FileViewerViewModel.Preview ready = viewModel.preview().getValue();
        return ready != null && ready.blocks().isEmpty() && ready.source().equals(source);
    }

    /** Sagt, warum eine Markdown-Datei nur als Quelltext erscheint; ein Hinweis zum Schreibschutz geht vor. */
    private void showPreviewHint(
            @NonNull final FileViewerViewModel.UiState state
    ) {
        final TextFileIo.Result text = state.text();
        if (readOnlyHintVisible || state.content() != FileViewerViewModel.Content.TEXT || text == null
                || !MarkdownParser.isMarkdownFile(viewModel.file().getName())) {
            return;
        }
        final boolean tooLarge = text.text().length() > MarkdownParser.MAX_CHARS;
        final boolean failed = previewFailed(text.text());
        binding.hint.setVisibility(tooLarge || failed ? View.VISIBLE : View.GONE);
        if (tooLarge) {
            binding.hint.setText(R.string.markdown_too_large);
        } else if (failed) {
            binding.hint.setText(R.string.markdown_failed);
        }
    }

    private void openLink(
            @NonNull final MarkdownLink link
    ) {
        if (link instanceof final MarkdownLink.Web web) {
            confirmWebLink(web.address());
        } else if (link instanceof final MarkdownLink.RepoFile file) {
            openRepoFile(file.path());
        }
    }

    /** Eine Webseite öffnet sich erst, nachdem die vollständige Adresse gezeigt und bestätigt wurde. */
    private void confirmWebLink(
            @NonNull final String address
    ) {
        if (linkDialog != null && linkDialog.isShowing()) {
            return;
        }
        linkDialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.markdown_link_title)
                .setMessage(address)
                .setPositiveButton(R.string.markdown_link_open, (dialog, which) -> openInBrowser(address))
                .setNegativeButton(R.string.activity_cancel, null)
                .show();
    }

    private void openInBrowser(
            @NonNull final String address
    ) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)));
        } catch (final ActivityNotFoundException noBrowser) {
            Snackbar.make(binding.getRoot(), R.string.markdown_link_no_app, Snackbar.LENGTH_LONG).show();
        }
    }

    /** Öffnet eine verlinkte Datei des Repos in einem weiteren Viewer. */
    private void openRepoFile(
            @NonNull final String path
    ) {
        final String directory = requireArguments().getString(ARG_DIRECTORY);
        if (!isRepoFile(directory, path)) {
            Snackbar.make(binding.getRoot(), getString(R.string.markdown_link_missing, path), Snackbar.LENGTH_LONG).show();
            return;
        }
        final Bundle arguments = new Bundle();
        arguments.putString(ARG_DIRECTORY, directory);
        arguments.putString(ARG_PATH, path);
        NavHostFragment.findNavController(this).navigate(R.id.fileViewerFragment, arguments);
    }

    /** Prüft den Pfad noch einmal am Dateisystem: Ein Verweis darf auch über eine Verknüpfung nicht aus dem Repo führen. */
    private static boolean isRepoFile(
            @NonNull final String directory,
            @NonNull final String path
    ) {
        try {
            return new RepoFiles(new File(directory)).resolve(path).isFile();
        } catch (final RepoFiles.FilesException notAllowed) {
            return false;
        }
    }

    private static boolean isInfo(
            final FileViewerViewModel.Content content
    ) {
        return content == FileViewerViewModel.Content.BINARY || content == FileViewerViewModel.Content.NOT_UTF8
                || content == FileViewerViewModel.Content.TOO_LARGE || content == FileViewerViewModel.Content.ERROR;
    }

    /** Zu große Dateien öffnen sich erst auf Nachfrage; über der harten Grenze gibt es den Knopf nicht, er täte nichts. */
    private void showTooLarge(
            final long bytes
    ) {
        final String size = Formatter.formatShortFileSize(requireContext(), bytes);
        if (bytes <= FileViewerViewModel.OPEN_ANYWAY_LIMIT_BYTES) {
            showInfo(R.drawable.ic_description, R.string.viewer_too_large_title, getString(R.string.viewer_too_large_body, size),
                    R.string.viewer_open_anyway, () -> viewModel.openAnyway());
        } else {
            final String limit = Formatter.formatShortFileSize(requireContext(), FileViewerViewModel.OPEN_ANYWAY_LIMIT_BYTES);
            showInfo(R.drawable.ic_description, R.string.viewer_too_large_title,
                    getString(R.string.viewer_over_open_limit_body, size, limit), 0, null);
        }
    }

    private void showInfo(
            final int icon,
            final int title,
            @NonNull final String body,
            final int actionText,
            @Nullable final Runnable action
    ) {
        binding.infoIcon.setImageResource(icon);
        binding.infoTitle.setText(title);
        binding.infoBody.setText(body);
        binding.infoBody.setVisibility(body.isEmpty() ? View.GONE : View.VISIBLE);
        if (action == null) {
            binding.infoAction.setVisibility(View.GONE);
        } else {
            binding.infoAction.setVisibility(View.VISIBLE);
            binding.infoAction.setText(actionText);
            binding.infoAction.setOnClickListener(button -> action.run());
        }
    }

    private void showText(
            @NonNull final FileViewerViewModel.UiState state
    ) {
        final TextFileIo.Result text = state.text();
        if (text == null) {
            return;
        }
        if (!textShown) {
            textShown = true;
            final Optional<String> draft = viewModel.draft();
            if (dirty && draft.isEmpty()) {
                // Nach dem Ende des Prozesses ist der Entwurf weg; die Datei selbst ist unverändert.
                dirty = false;
            }
            suppressDirty = true;
            binding.code.setText(dirty && editing ? draft.orElse(text.text()) : text.text(), TextView.BufferType.EDITABLE);
            suppressDirty = false;
            syntax.textLoaded();
            applyMode();
            if (openInEditMode && text.isEditable() && !editing) {
                openInEditMode = false;
                enterEditMode();
            }
            if (openAtLine > 0) {
                final int line = openAtLine;
                openAtLine = 0;
                // Erst nach dem Layout ist bekannt, wo die Zeile liegt.
                OneShotPreDrawListener.add(binding.code, () -> gotoLine(line));
            }
        }
        final int lines = text.text().isEmpty() ? 0 : countLines(text.text());
        binding.toolbar.setSubtitle(getResources().getQuantityString(R.plurals.viewer_line_count, lines, lines)
                + " · " + (text.lineEnding() == TextFileIo.LineEnding.CRLF ? "CRLF" : text.lineEnding() == TextFileIo.LineEnding.MIXED ? "LF/CRLF" : "LF"));
        final Optional<GitLfs.Pointer> lfsPointer = GitLfs.parsePointer(text.text());
        final int hint = !text.isEditable()
                ? (text.lineEnding() == TextFileIo.LineEnding.MIXED ? R.string.viewer_read_only_mixed : R.string.viewer_read_only_large)
                : 0;
        readOnlyHintVisible = hint != 0 || lfsPointer.isPresent();
        binding.hint.setVisibility(readOnlyHintVisible ? View.VISIBLE : View.GONE);
        if (lfsPointer.isPresent()) {
            binding.hint.setText(getString(R.string.viewer_lfs_pointer,
                    Formatter.formatShortFileSize(requireContext(), lfsPointer.get().size())));
        } else if (hint != 0) {
            binding.hint.setText(hint);
        }
    }

    private static int countLines(
            final String text
    ) {
        int lines = 1;
        for (int index = text.indexOf('\n'); index >= 0 && index < text.length() - 1; index = text.indexOf('\n', index + 1)) {
            lines += 1;
        }
        return lines;
    }

    private void updateMenu(
            @NonNull final FileViewerViewModel.UiState state
    ) {
        final Menu menu = binding.toolbar.getMenu();
        final boolean isText = state.content() == FileViewerViewModel.Content.TEXT;
        final boolean editable = isText && state.text() != null && state.text().isEditable();
        menu.findItem(R.id.action_edit).setVisible(isText && editable && !editing);
        menu.findItem(R.id.action_done).setVisible(editing);
        menu.findItem(R.id.action_save).setVisible(editing);
        menu.findItem(R.id.action_save).setEnabled(dirty);
        menu.findItem(R.id.action_undo).setVisible(editing);
        menu.findItem(R.id.action_redo).setVisible(editing);
        // Suchen, Umbruch und Zeilensprung gehören zum Quelltext.
        final boolean source = isText && !showsPreview(state);
        menu.findItem(R.id.action_find).setVisible(source);
        menu.findItem(R.id.action_wrap).setVisible(source);
        menu.findItem(R.id.action_wrap).setChecked(wrap);
        menu.findItem(R.id.action_goto_line).setVisible(source);
        menu.findItem(R.id.action_save_and_commit).setVisible(editing);
        menu.findItem(R.id.action_blame).setVisible(isText && !editing);
        menu.findItem(R.id.action_history).setVisible(!editing && state.content() != FileViewerViewModel.Content.ERROR);
        leaveGuard.setEnabled(editing && dirty);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Bearbeiten                                                                                 */
    /* ------------------------------------------------------------------------------------------ */

    private void applyMode() {
        final CodeEditText code = binding.code;
        // setTextIsSelectable setzt den Text intern neu; das ist keine Eingabe und darf die Datei nicht als geändert markieren.
        final boolean wasSuppressed = suppressDirty;
        suppressDirty = true;
        if (editing) {
            code.setTextIsSelectable(false);
            code.setKeyListener(editKeyListener);
            code.setCursorVisible(true);
            code.setShowSoftInputOnFocus(true);
        } else {
            code.setKeyListener(null);
            code.setTextIsSelectable(true);
            code.setCursorVisible(false);
        }
        suppressDirty = wasSuppressed;
        binding.replaceRow.setVisibility(editing && binding.findBar.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
    }

    private void enterEditMode() {
        editing = true;
        applyMode();
        // Erst den Quelltext zeigen: Eine ausgeblendete Ansicht nimmt keinen Fokus an.
        refreshMode();
        binding.code.requestFocus();
        final InputMethodManager keyboard = requireContext().getSystemService(InputMethodManager.class);
        keyboard.showSoftInput(binding.code, InputMethodManager.SHOW_IMPLICIT);
    }

    private void openBlame() {
        final Bundle arguments = new Bundle();
        arguments.putString(BlameFragment.ARG_DIRECTORY, requireArguments().getString(ARG_DIRECTORY));
        arguments.putString(BlameFragment.ARG_PATH, viewModel.path());
        NavHostFragment.findNavController(this).navigate(R.id.blameFragment, arguments);
    }

    private void openHistory() {
        final Bundle arguments = new Bundle();
        arguments.putString(HistoryFragment.ARG_DIRECTORY, requireArguments().getString(ARG_DIRECTORY));
        arguments.putString(HistoryFragment.ARG_PATH, viewModel.path());
        NavHostFragment.findNavController(this).navigate(R.id.historyFragment, arguments);
    }

    private void leaveEditMode() {
        editing = false;
        dirty = false;
        applyMode();
        hideKeyboard();
        binding.keyBar.setVisibility(View.GONE);
        refreshMode();
    }

    private void refreshMenu() {
        final FileViewerViewModel.UiState state = viewModel.state().getValue();
        if (state != null) {
            updateMenu(state);
        }
    }

    private void hideKeyboard() {
        final InputMethodManager keyboard = requireContext().getSystemService(InputMethodManager.class);
        keyboard.hideSoftInputFromWindow(binding.code.getWindowToken(), 0);
    }

    private void setupAutoIndent() {
        binding.code.addTextChangedListener(new TextWatcher() {
            private boolean newlineInserted;
            private int insertedAt;

            @Override
            public void beforeTextChanged(
                    final CharSequence text,
                    final int start,
                    final int count,
                    final int after
            ) {
                // nichts vorzubereiten
            }

            @Override
            public void onTextChanged(
                    final CharSequence text,
                    final int start,
                    final int before,
                    final int count
            ) {
                newlineInserted = editing && !suppressDirty && before == 0 && count == 1 && text.charAt(start) == '\n';
                insertedAt = start;
            }

            @Override
            public void afterTextChanged(
                    final Editable editable
            ) {
                syntax.textChanged();
                forgetMatches();
                if (suppressDirty) {
                    return;
                }
                if (!dirty && editing) {
                    dirty = true;
                    refreshMenu();
                }
                if (newlineInserted) {
                    newlineInserted = false;
                    copyIndent(editable, insertedAt);
                }
            }
        });
    }

    /** Übernimmt die Einrückung der vorigen Zeile in die neue. */
    private void copyIndent(
            final Editable editable,
            final int newlineAt
    ) {
        int lineStart = newlineAt;
        while (lineStart > 0 && editable.charAt(lineStart - 1) != '\n') {
            lineStart -= 1;
        }
        int end = lineStart;
        while (end < newlineAt && (editable.charAt(end) == ' ' || editable.charAt(end) == '\t')) {
            end += 1;
        }
        if (end > lineStart) {
            suppressDirty = true;
            editable.insert(newlineAt + 1, editable.subSequence(lineStart, end));
            suppressDirty = false;
        }
    }

    private void buildKeyBar() {
        final LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (final String key : KEYS) {
            final TextView button = (TextView) inflater.inflate(R.layout.item_editor_key, binding.keys, false);
            button.setText(key);
            button.setContentDescription(key.equals("⇥") ? "Tab" : key);
            button.setOnClickListener(view -> insertKey(key));
            binding.keys.addView(button);
        }
    }

    private void insertKey(
            @NonNull final String key
    ) {
        final Editable editable = binding.code.getText();
        if (editable == null) {
            return;
        }
        final String insert = key.equals("⇥") ? indentUnit(editable) : key;
        final int start = Math.max(0, binding.code.getSelectionStart());
        final int end = Math.max(0, binding.code.getSelectionEnd());
        final int from = Math.min(start, end);
        editable.replace(from, Math.max(start, end), insert);
        // Nach dem Ersetzen einer Auswahl bliebe das Eingefügte markiert, und der nächste Tastendruck überschriebe es.
        binding.code.setSelection(from + insert.length());
    }

    /** Ein Tabulator, wenn die Datei Tabs zum Einrücken nutzt, sonst vier Leerzeichen. */
    private static String indentUnit(
            final CharSequence text
    ) {
        for (int index = 0; index < text.length() - 1; index += 1) {
            if (text.charAt(index) == '\n' && text.charAt(index + 1) == '\t') {
                return "\t";
            }
        }
        return "    ";
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Menü                                                                                       */
    /* ------------------------------------------------------------------------------------------ */

    private boolean onMenuItem(
            @NonNull final MenuItem item
    ) {
        final int id = item.getItemId();
        if (id == R.id.action_edit) {
            enterEditMode();
        } else if (id == R.id.action_done) {
            if (dirty) {
                confirmLeave();
            } else {
                leaveEditMode();
            }
        } else if (id == R.id.action_save) {
            save(false, false);
        } else if (id == R.id.action_undo) {
            binding.code.onTextContextMenuItem(android.R.id.undo);
        } else if (id == R.id.action_redo) {
            binding.code.onTextContextMenuItem(android.R.id.redo);
        } else if (id == R.id.action_find) {
            toggleFindBar(true);
        } else if (id == R.id.action_wrap) {
            wrap = !wrap;
            preferences.put(KEY_WRAP, wrap ? "1" : "0");
            applyWrap();
            refreshMenu();
        } else if (id == R.id.action_goto_line) {
            askForLine();
        } else if (id == R.id.action_save_and_commit) {
            save(false, true);
        } else if (id == R.id.action_blame) {
            openBlame();
        } else if (id == R.id.action_history) {
            openHistory();
        } else if (id == R.id.action_open_external) {
            if (!ExternalFiles.open(requireContext(), viewModel.file())) {
                Snackbar.make(binding.getRoot(), R.string.files_no_app, Snackbar.LENGTH_LONG).show();
            }
        } else if (id == R.id.action_share) {
            if (!ExternalFiles.share(requireContext(), viewModel.file())) {
                Snackbar.make(binding.getRoot(), R.string.files_no_app, Snackbar.LENGTH_LONG).show();
            }
        } else {
            return false;
        }
        return true;
    }

    /** Ohne Umbruch liegt das Textfeld in einem waagerecht scrollbaren Container, mit Umbruch direkt im Halter. */
    private void applyWrap() {
        final CodeEditText code = binding.code;
        final android.widget.FrameLayout holder = binding.textHolder;
        holder.removeAllViews();
        horizontalHolder.removeAllViews();
        code.setHorizontallyScrolling(!wrap);
        if (wrap) {
            holder.addView(code, new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            horizontalHolder.addView(code, new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            holder.addView(horizontalHolder, new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (syntax != null) {
            syntax.viewChanged();
        }
    }

    private void askForLine() {
        final DialogNewFolderBinding dialogBinding = DialogNewFolderBinding.inflate(getLayoutInflater());
        dialogBinding.nameLayout.setHint(getString(R.string.viewer_line_hint));
        dialogBinding.nameInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        final AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.viewer_goto_line)
                .setView(dialogBinding.getRoot())
                .setPositiveButton(R.string.viewer_goto, (shown, which) -> {
                    try {
                        gotoLine(Integer.parseInt(String.valueOf(dialogBinding.nameInput.getText()).trim()));
                    } catch (final NumberFormatException notANumber) {
                        // Keine Zahl: nichts zu tun.
                    }
                })
                .setNegativeButton(R.string.activity_cancel, null)
                .create();
        dialog.show();
    }

    private void gotoLine(
            final int line
    ) {
        final Editable text = binding.code.getText();
        if (text == null || line < 1) {
            return;
        }
        // Einmal kopieren: toString() je Zeile machte den Sprung in einer großen Datei quadratisch langsam.
        final String content = text.toString();
        int offset = 0;
        for (int current = 1; current < line; current += 1) {
            final int next = content.indexOf('\n', offset);
            if (next < 0) {
                break;
            }
            offset = next + 1;
        }
        binding.code.setSelection(offset);
        revealOffset(offset);
    }

    private void revealOffset(
            final int offset
    ) {
        final Layout layout = binding.code.getLayout();
        if (layout == null) {
            return;
        }
        final int y = layout.getLineTop(layout.getLineForOffset(offset)) + binding.code.getTotalPaddingTop();
        final NestedScrollView scroll = binding.textScroll;
        scroll.post(() -> scroll.smoothScrollTo(0, Math.max(0, y - scroll.getHeight() / 3)));
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Suchen und Ersetzen                                                                        */
    /* ------------------------------------------------------------------------------------------ */

    private void setupFind() {
        binding.findInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    final CharSequence text,
                    final int start,
                    final int count,
                    final int after
            ) {
                // nichts vorzubereiten
            }

            @Override
            public void onTextChanged(
                    final CharSequence text,
                    final int start,
                    final int before,
                    final int count
            ) {
                runSearch(true);
            }

            @Override
            public void afterTextChanged(
                    final Editable editable
            ) {
                // nichts nachzuarbeiten
            }
        });
        binding.findInput.setOnEditorActionListener((view, actionId, event) -> {
            step(1);
            return true;
        });
        binding.findNext.setOnClickListener(button -> step(1));
        binding.findPrevious.setOnClickListener(button -> step(-1));
        binding.findClose.setOnClickListener(button -> toggleFindBar(false));
        binding.replaceOne.setOnClickListener(button -> replaceCurrent());
        binding.replaceAll.setOnClickListener(button -> replaceAll());
    }

    private void toggleFindBar(
            final boolean show
    ) {
        binding.findBar.setVisibility(show ? View.VISIBLE : View.GONE);
        binding.replaceRow.setVisibility(show && editing ? View.VISIBLE : View.GONE);
        if (show) {
            binding.findInput.requestFocus();
            final InputMethodManager keyboard = requireContext().getSystemService(InputMethodManager.class);
            keyboard.showSoftInput(binding.findInput, InputMethodManager.SHOW_IMPLICIT);
        } else {
            clearHighlights();
            matches.clear();
            hideKeyboard();
        }
    }

    private String query() {
        return String.valueOf(binding.findInput.getText());
    }

    private void runSearch(
            final boolean jumpToFirst
    ) {
        matches.clear();
        currentMatch = -1;
        clearHighlights();
        final String needle = query();
        final Editable text = binding.code.getText();
        if (needle.isEmpty() || text == null) {
            binding.findCount.setText("");
            return;
        }
        // Ein Muster statt toLowerCase: Umwandlungen wie „İ“ ändern die Länge des Textes, die Treffer lägen dann an der
        // falschen Stelle, und „Alle ersetzen“ risse fremde Zeichen mit.
        final Matcher matcher = searchPattern(needle).matcher(text);
        while (matches.size() < MAX_MATCHES && matcher.find()) {
            matches.add(matcher.start());
        }
        highlightMatches();
        if (matches.isEmpty()) {
            binding.findCount.setText(R.string.viewer_find_none);
        } else if (jumpToFirst) {
            final int caret = Math.max(0, binding.code.getSelectionStart());
            int first = 0;
            while (first < matches.size() - 1 && matches.get(first) < caret) {
                first += 1;
            }
            select(first);
        }
    }

    private static Pattern searchPattern(
            final String needle
    ) {
        return Pattern.compile(Pattern.quote(needle), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /**
     * Getippter Text verschiebt die Treffer; mit den alten Positionen liefen Markieren und Ersetzen hinter das Textende
     * (Absturz) oder ersetzten fremde Zeichen. Der nächste Schritt sucht neu.
     */
    private void forgetMatches() {
        if (matches.isEmpty()) {
            return;
        }
        matches.clear();
        currentMatch = -1;
        if (binding != null) {
            binding.findCount.setText("");
        }
    }

    private void step(
            final int direction
    ) {
        if (matches.isEmpty()) {
            runSearch(true);
            return;
        }
        select((currentMatch + direction + matches.size()) % matches.size());
    }

    private void select(
            final int index
    ) {
        final Editable text = binding.code.getText();
        if (text == null) {
            return;
        }
        currentMatch = index;
        highlightMatches();
        final int start = matches.get(index);
        final int end = start + query().length();
        final int primary = MaterialColors.getColor(binding.code, androidx.appcompat.R.attr.colorPrimary);
        final int onPrimary = MaterialColors.getColor(binding.code, com.google.android.material.R.attr.colorOnPrimary);
        text.setSpan(new BackgroundColorSpan(primary), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new MatchTextSpan(onPrimary), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        binding.findCount.setText(getString(R.string.viewer_find_count, index + 1, matches.size()));
        revealOffset(start);
    }

    /** Hebt alle Treffer sanft hervor; der aktuelle bekommt danach die kräftige Farbe. */
    private void highlightMatches() {
        final Editable text = binding.code.getText();
        if (text == null) {
            return;
        }
        clearHighlights();
        final int background = MaterialColors.getColor(binding.code, com.google.android.material.R.attr.colorSecondaryContainer);
        final int length = query().length();
        for (final int start : matches) {
            text.setSpan(new BackgroundColorSpan(background), start, start + length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private void clearHighlights() {
        final Editable text = binding.code.getText();
        if (text == null) {
            return;
        }
        for (final BackgroundColorSpan span : text.getSpans(0, text.length(), BackgroundColorSpan.class)) {
            text.removeSpan(span);
        }
        for (final MatchTextSpan span : text.getSpans(0, text.length(), MatchTextSpan.class)) {
            text.removeSpan(span);
        }
    }

    /** Textfarbe des aktuellen Suchtreffers; eigene Klasse, damit das Entfernen die Syntaxfärbung nicht mitnimmt. */
    private static final class MatchTextSpan extends ForegroundColorSpan {

        private MatchTextSpan(
                final int color
        ) {
            super(color);
        }
    }

    private void replaceCurrent() {
        final Editable text = binding.code.getText();
        if (!editing || text == null || currentMatch < 0 || currentMatch >= matches.size()) {
            return;
        }
        final int start = matches.get(currentMatch);
        final String replacement = String.valueOf(binding.replaceInput.getText());
        text.replace(start, start + query().length(), replacement);
        // Weiter hinter dem Ersetzten: Vom Cursor aus zu suchen träfe wieder dieselbe Stelle („foo“ → „foobar“ → „foobarbar“).
        runSearch(false);
        selectFrom(start + replacement.length());
    }

    /** Wählt den ersten Treffer ab dieser Stelle, hinter dem letzten wieder den ersten. */
    private void selectFrom(
            final int offset
    ) {
        if (matches.isEmpty()) {
            return;
        }
        int next = 0;
        while (next < matches.size() && matches.get(next) < offset) {
            next += 1;
        }
        select(next % matches.size());
    }

    private void replaceAll() {
        final Editable text = binding.code.getText();
        if (!editing || text == null || query().isEmpty()) {
            return;
        }
        clearHighlights();
        final String replacement = String.valueOf(binding.replaceInput.getText());
        // Einmal neu aufbauen und in einem Schritt einsetzen: Ein replace je Treffer zählte jedes Mal alle Zeilen neu und
        // fror bei Tausenden Treffern die App ein; so ist es auch ein einziger Rückgängig-Schritt.
        final Matcher matcher = searchPattern(query()).matcher(text);
        final StringBuilder replaced = new StringBuilder(text.length());
        int copiedUpTo = 0;
        boolean found = false;
        while (matcher.find()) {
            replaced.append(text, copiedUpTo, matcher.start()).append(replacement);
            copiedUpTo = matcher.end();
            found = true;
        }
        if (found) {
            replaced.append(text, copiedUpTo, text.length());
            final int caret = binding.code.getSelectionStart();
            text.replace(0, text.length(), replaced);
            binding.code.setSelection(Math.max(0, Math.min(caret, text.length())));
        }
        runSearch(false);
    }

    /* ------------------------------------------------------------------------------------------ */
    /* Speichern                                                                                  */
    /* ------------------------------------------------------------------------------------------ */

    /** Erinnert sich, ob nach dem Speichern der Commit-Dialog des Repos folgen soll. */
    private boolean commitAfterSave;

    private void save(
            final boolean force,
            final boolean thenCommit
    ) {
        clearHighlights();
        final boolean started = viewModel.save(String.valueOf(binding.code.getText()), force);
        // Läuft schon ein Speichern, kommt der Wunsch nach dem Commit höchstens dazu; ein schlichtes „Speichern“ nimmt ihn nicht weg.
        commitAfterSave = started ? thenCommit : commitAfterSave || thenCommit;
    }

    private void onSaveResult(
            @Nullable final Event<FileViewerViewModel.SaveResult> event
    ) {
        final FileViewerViewModel.SaveResult result = event == null ? null : event.consume();
        if (result == null) {
            return;
        }
        switch (result.outcome()) {
            case SAVED:
                // Verglichen wird mit dem wirklich geschriebenen Text: Ein weiterer Tipp auf „Speichern“ während des Schreibens
                // wird nicht angenommen, und was seitdem getippt wurde, steht noch nicht in der Datei.
                dirty = !result.text().equals(String.valueOf(binding.code.getText()));
                refreshMenu();
                Snackbar.make(binding.getRoot(), R.string.viewer_saved, Snackbar.LENGTH_SHORT).show();
                // Wurde beim Speichern weitergetippt, bliebe das beim Sprung zum Commit ungespeichert zurück.
                final boolean thenCommit = commitAfterSave && !dirty;
                commitAfterSave = false;
                if (thenCommit) {
                    requestCommit();
                }
                break;
            case CHANGED_ON_DISK:
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.viewer_changed_title)
                        .setMessage(R.string.viewer_changed_body)
                        .setPositiveButton(R.string.viewer_overwrite, (dialog, which) -> save(true, commitAfterSave))
                        .setNegativeButton(R.string.activity_cancel, null)
                        .show();
                break;
            case FAILED:
            default:
                commitAfterSave = false;
                Snackbar.make(binding.getRoot(), R.string.viewer_save_failed, Snackbar.LENGTH_LONG).show();
                break;
        }
    }

    /**
     * Geht zum Repo zurück und lässt dort die Datei vormerken und den Commit-Dialog öffnen. Das Repo-Detail merkt vor und lädt
     * danach neu; vorher lief das Vormerken hier im Hintergrund neben dem Neuladen her, und der Dialog sah oft „nichts
     * vorgemerkt“ und bot „Alle vormerken“ an.
     */
    private void requestCommit() {
        final Bundle request = new Bundle();
        request.putString(RepoDetailFragment.REQUEST_COMMIT_PATH, viewModel.path());
        getParentFragmentManager().setFragmentResult(RepoDetailFragment.REQUEST_COMMIT_KEY, request);
        NavHostFragment.findNavController(this).popBackStack(R.id.repoDetailFragment, false);
    }

    private void confirmLeave() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.viewer_unsaved_title)
                .setMessage(R.string.viewer_unsaved_body)
                .setPositiveButton(R.string.viewer_unsaved_save, (dialog, which) -> save(false, false))
                .setNegativeButton(R.string.viewer_unsaved_discard, (dialog, which) -> {
                    dirty = false;
                    leaveGuard.setEnabled(false);
                    requireActivity().getOnBackPressedDispatcher().onBackPressed();
                })
                .setNeutralButton(R.string.viewer_unsaved_cancel, null)
                .show();
    }
}
