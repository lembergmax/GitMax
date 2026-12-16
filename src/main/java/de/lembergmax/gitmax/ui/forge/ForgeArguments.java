package de.lembergmax.gitmax.ui.forge;

import android.os.Bundle;

import androidx.annotation.NonNull;

import de.lembergmax.gitmax.domain.model.ForgeItem;
import de.lembergmax.gitmax.repository.ForgeRepository;

/** Ein Eintrag als Argument der Detailansicht. */
final class ForgeArguments {

    private ForgeArguments() {
    }

    @NonNull
    static Bundle of(
            @NonNull final ForgeRepository.Entry entry
    ) {
        final ForgeItem item = entry.item();
        final Bundle bundle = new Bundle();
        bundle.putString("account", entry.accountId());
        bundle.putBoolean("request", item.changeRequest());
        bundle.putString("project", item.project());
        bundle.putString("projectId", item.projectId());
        bundle.putLong("number", item.number());
        bundle.putString("title", item.title());
        bundle.putString("author", item.author());
        bundle.putString("body", item.body());
        bundle.putBoolean("draft", item.draft());
        bundle.putLong("created", item.createdMillis());
        bundle.putString("url", item.webUrl());
        bundle.putString("source", item.sourceBranch());
        bundle.putString("target", item.targetBranch());
        bundle.putString("sha", item.headSha());
        bundle.putBoolean("fork", item.fromFork());
        return bundle;
    }

    @NonNull
    static ForgeRepository.Entry read(
            @NonNull final Bundle bundle
    ) {
        return new ForgeRepository.Entry(bundle.getString("account", ""), new ForgeItem(bundle.getBoolean("request"),
                bundle.getString("project", ""), bundle.getString("projectId", ""), bundle.getLong("number"),
                bundle.getString("title", ""), bundle.getString("author", ""), bundle.getString("body", ""),
                bundle.getBoolean("draft"), bundle.getLong("created"), bundle.getString("url", ""),
                bundle.getString("source", ""), bundle.getString("target", ""), bundle.getString("sha", ""),
                bundle.getBoolean("fork")));
    }
}
