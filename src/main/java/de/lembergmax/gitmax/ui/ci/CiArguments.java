package de.lembergmax.gitmax.ui.ci;

import android.os.Bundle;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.CiJob;
import de.lembergmax.gitmax.domain.model.CiStatus;
import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.domain.model.ForgeProject;
import de.lembergmax.gitmax.repository.CiRepository;

import java.io.File;
import java.util.Optional;

/**
 * Die Argumente der CI-Bildschirme. Ein Bildschirm kennt sein Projekt entweder über den Ordner des Repos (Repo-Menü, Meldung) oder
 * über Konto und Projekt (Pull-/Merge-Request, die Schritte von dort weiter).
 */
public final class CiArguments {

    static final String DIRECTORY = "directory";
    private static final String ACCOUNT = "account";
    private static final String PROJECT = "project";
    private static final String PROJECT_ID = "projectId";
    private static final String RUN = "run";
    private static final String REQUEST = "request";
    private static final String SHA = "sha";
    private static final String JOB = "job";
    private static final String JOB_NAME = "jobName";
    private static final String JOB_STATUS = "jobStatus";
    private static final String JOB_URL = "jobUrl";

    private CiArguments() {
    }

    /** Die Läufe eines Repos. */
    @NonNull
    public static Bundle repo(
            @NonNull final File directory
    ) {
        final Bundle bundle = new Bundle();
        bundle.putString(DIRECTORY, directory.getAbsolutePath());
        return bundle;
    }

    /** Die Läufe zu einem Pull-/Merge-Request. */
    @NonNull
    public static Bundle request(
            @NonNull final String accountId,
            @NonNull final ForgeItem item
    ) {
        final Bundle bundle = target(new CiRepository.Target(accountId,
                new ForgeProject(item.project(), item.projectId())));
        bundle.putLong(REQUEST, item.number());
        bundle.putString(SHA, item.headSha());
        return bundle;
    }

    /** Ein Lauf eines Repos, wie ihn die Meldung nennt. */
    @NonNull
    static Bundle run(
            @NonNull final File directory,
            final long run
    ) {
        final Bundle bundle = repo(directory);
        bundle.putLong(RUN, run);
        return bundle;
    }

    @NonNull
    static Bundle run(
            @NonNull final CiRepository.Target target,
            final long run
    ) {
        final Bundle bundle = target(target);
        bundle.putLong(RUN, run);
        return bundle;
    }

    @NonNull
    static Bundle job(
            @NonNull final CiRepository.Target target,
            @NonNull final CiJob job
    ) {
        final Bundle bundle = target(target);
        bundle.putLong(JOB, job.id());
        bundle.putString(JOB_NAME, job.name());
        bundle.putString(JOB_STATUS, job.status().name());
        bundle.putString(JOB_URL, job.webUrl());
        return bundle;
    }

    /** Konto und Projekt; leer, wenn die Argumente stattdessen den Ordner nennen. */
    @NonNull
    static Optional<CiRepository.Target> target(
            @NonNull final Bundle bundle
    ) {
        final String account = bundle.getString(ACCOUNT, "");
        final String project = bundle.getString(PROJECT, "");
        if (account.isEmpty() || project.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new CiRepository.Target(account, new ForgeProject(project, bundle.getString(PROJECT_ID, ""))));
    }

    static long runId(
            @NonNull final Bundle bundle
    ) {
        return bundle.getLong(RUN);
    }

    /** Der Request, dessen Läufe gezeigt werden; nur Projekt, Nummer und Commit sind bekannt. */
    @NonNull
    static Optional<ForgeItem> request(
            @NonNull final Bundle bundle
    ) {
        final long number = bundle.getLong(REQUEST);
        if (number <= 0L) {
            return Optional.empty();
        }
        return Optional.of(new ForgeItem(true, bundle.getString(PROJECT, ""), bundle.getString(PROJECT_ID, ""), number,
                "", "", "", false, 0L, "", "", "", bundle.getString(SHA, ""), false));
    }

    static long jobId(
            @NonNull final Bundle bundle
    ) {
        return bundle.getLong(JOB);
    }

    @NonNull
    static String jobName(
            @NonNull final Bundle bundle
    ) {
        return bundle.getString(JOB_NAME, "");
    }

    @NonNull
    static CiStatus jobStatus(
            @NonNull final Bundle bundle
    ) {
        final String name = bundle.getString(JOB_STATUS, "");
        for (final CiStatus status : CiStatus.values()) {
            if (status.name().equals(name)) {
                return status;
            }
        }
        return CiStatus.UNKNOWN;
    }

    @NonNull
    static String jobUrl(
            @NonNull final Bundle bundle
    ) {
        return bundle.getString(JOB_URL, "");
    }

    private static Bundle target(
            final CiRepository.Target target
    ) {
        final Bundle bundle = new Bundle();
        bundle.putString(ACCOUNT, target.accountId());
        bundle.putString(PROJECT, target.project().path());
        bundle.putString(PROJECT_ID, target.project().id());
        return bundle;
    }
}
