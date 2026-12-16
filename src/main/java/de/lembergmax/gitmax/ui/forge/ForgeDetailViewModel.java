package de.lembergmax.gitmax.ui.forge;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.CiState;
import de.lembergmax.gitmax.domain.model.ForgeComment;
import de.lembergmax.gitmax.domain.model.ForgeDetails;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.RequestCheckout;
import de.lembergmax.gitmax.ops.Operations;
import de.lembergmax.gitmax.provider.ProviderException;
import de.lembergmax.gitmax.repository.ForgeRepository;
import de.lembergmax.gitmax.ui.common.ProviderErrorTexts;

import java.util.List;

/** Ein Request oder Issue mit Prüfergebnis und Gespräch. */
public final class ForgeDetailViewModel extends AndroidViewModel {

    /**
     * @param item     mit Branches, sobald sie geladen sind
     * @param comments leer, solange sie laden
     * @param error    warum etwas fehlt
     * @param checkout Auftrag zum Auschecken, {@code null} ohne lokales Repo
     */
    record State(
            boolean loading,
            @NonNull ForgeItem item,
            @NonNull CiState ci,
            @NonNull List<ForgeComment> comments,
            @Nullable String error,
            @Nullable RequestCheckout checkout
    ) {
    }

    private final ServiceLocator services;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private ForgeRepository.Entry entry;
    private int generation;

    public ForgeDetailViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    void start(
            @NonNull final ForgeRepository.Entry shown
    ) {
        if (entry == null) {
            entry = shown;
            load();
        }
    }

    @NonNull
    LiveData<State> state() {
        return state;
    }

    /**
     * Reiht das Auschecken ein. Gibt {@code false} zurück, wenn für das Repo schon ein Vorgang wartet oder läuft.
     */
    boolean checkOut(
            @NonNull final RequestCheckout checkout
    ) {
        if (services.operations().hasActive(checkout.repo())) {
            return false;
        }
        services.operations().enqueue(Operations.checkoutRequest(checkout));
        return true;
    }

    void load() {
        generation += 1;
        final int current = generation;
        state.setValue(new State(true, entry.item(), CiState.NONE, List.of(), null, null));
        services.io().execute(() -> {
            ForgeItem item = entry.item();
            CiState ci = CiState.NONE;
            List<ForgeComment> comments = List.of();
            String error = null;
            RequestCheckout checkout = null;
            try {
                if (item.changeRequest()) {
                    final ForgeDetails details = services.forge().details(entry.accountId(), item);
                    item = details.item();
                    ci = details.ci();
                    final ForgeItem full = item;
                    checkout = services.forge().localClone(entry.accountId(), full)
                            .flatMap(clone -> services.forge().checkout(entry.accountId(), full, clone))
                            .orElse(null);
                }
                comments = services.forge().comments(entry.accountId(), item);
            } catch (final ProviderException failed) {
                error = ProviderErrorTexts.describe(getApplication(), failed);
            } finally {
                final State loaded = new State(false, item, ci, comments, error, checkout);
                main.post(() -> {
                    if (current == generation) {
                        state.setValue(loaded);
                    }
                });
            }
        });
    }
}
