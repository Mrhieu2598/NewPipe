package org.schabi.newpipe.fragments.home;

import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.R;
import org.schabi.newpipe.error.UserAction;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.fragments.list.BaseListInfoFragment;
import org.schabi.newpipe.info_list.ItemViewMode;
import org.schabi.newpipe.util.ExtractorHelper;

import java.util.Collections;
import java.util.List;

import io.reactivex.rxjava3.core.Single;

/**
 * A home topic ("Music", "Gaming", ...) shown as a video list.
 * YouTube removed its trending pages, so topics are backed by a video search
 * for the topic instead of the old trending kiosks.
 */
public class TopicFragment extends BaseListInfoFragment<InfoItem, SearchInfo> {
    private static final List<String> VIDEOS_ONLY = Collections.singletonList("videos");

    public static TopicFragment getInstance(final int serviceId, @NonNull final String query) {
        final TopicFragment instance = new TopicFragment();
        instance.setInitialData(serviceId,
                "https://www.youtube.com/results?search_query=" + Uri.encode(query), query);
        return instance;
    }

    public TopicFragment() {
        super(UserAction.SEARCHED);
    }

    @Override
    public View onCreateView(@NonNull final LayoutInflater inflater,
                             @Nullable final ViewGroup container,
                             @Nullable final Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_related_items, container, false);
    }

    @Override
    protected Single<SearchInfo> loadResult(final boolean forceLoad) {
        return ExtractorHelper.searchFor(serviceId, name, VIDEOS_ONLY, "")
                .map(info -> {
                    // search meta-info problems are not interesting on a home topic
                    try {
                        info.getErrors().clear();
                    } catch (final UnsupportedOperationException ignored) {
                        // keep them, they will only be shown in a snackbar
                    }
                    return info;
                });
    }

    @Override
    protected Single<ListExtractor.InfoItemsPage<InfoItem>> loadMoreItemsLogic() {
        return ExtractorHelper.getMoreSearchItems(serviceId, name, VIDEOS_ONLY, "",
                currentNextPage);
    }

    @Override
    public void setTitle(final String title) {
        // The home tab keeps its own title
    }

    @Override
    public void onCreateOptionsMenu(@NonNull final Menu menu,
                                    @NonNull final MenuInflater inflater) {
        // No extra menu entries for home topics
    }

    @Override
    protected ItemViewMode getItemViewMode() {
        final ItemViewMode mode = super.getItemViewMode();
        return mode == ItemViewMode.GRID ? ItemViewMode.GRID : ItemViewMode.CARD;
    }
}
