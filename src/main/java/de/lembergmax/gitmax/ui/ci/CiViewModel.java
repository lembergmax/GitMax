package de.lembergmax.gitmax.ui.ci;

import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;

import de.lembergmax.gitmax.R;
import de.lembergmax.gitmax.ServiceLocator;
import de.lembergmax.gitmax.domain.model.ProviderType;
import de.lembergmax.gitmax.repository.CiRepository;

import java.io.File;

/** Gemeinsames der CI-Bildschirme: herausfinden, zu welchem Projekt die Argumente gehören. */
abstract class CiViewModel extends AndroidViewModel {

    /** Das Projekt und welche Texte zu seinem Anbieter passen. */
    record Project(
            @NonNull CiRepository.Target target,
            boolean gitlab
    ) {
    }

    /** Die Argumente führen zu keinem Projekt. */
    static final class UnknownProject extends Exception {

        @StringRes
        private final int text;

        private UnknownProject(
                @StringRes final int text
        ) {
            this.text = text;
        }

        @StringRes
        int text() {
            return text;
        }
    }

    final ServiceLocator services;
    final Handler main = new Handler(Looper.getMainLooper());

    CiViewModel(
            @NonNull final Application application
    ) {
        super(application);
        this.services = ServiceLocator.from(application);
    }

    /**
     * Gehört auf einen Hintergrund-Thread. Ein genannter Ordner muss ein Repo aus den Arbeitsordnern sein: Die Angabe kann aus
     * einem nachgestellten Intent stammen (siehe {@link CiLink}).
     */
    @NonNull
    final Project project(
            @NonNull final Bundle arguments
    ) throws UnknownProject {
        final CiRepository.Target target;
        final String path = arguments.getString(CiArguments.DIRECTORY);
        if (path == null) {
            target = CiArguments.target(arguments).orElseThrow(() -> new UnknownProject(R.string.forge_no_account));
        } else {
            final File directory = new File(path);
            if (services.localRepos().scan(() -> false).stream().noneMatch(repo -> repo.directory().equals(directory))) {
                throw new UnknownProject(R.string.ci_repo_gone);
            }
            target = services.ci().target(directory).orElseThrow(() -> new UnknownProject(R.string.forge_no_account));
        }
        final ProviderType provider = services.ci().provider(target.accountId())
                .orElseThrow(() -> new UnknownProject(R.string.forge_no_account));
        return new Project(target, provider == ProviderType.GITLAB);
    }
}
