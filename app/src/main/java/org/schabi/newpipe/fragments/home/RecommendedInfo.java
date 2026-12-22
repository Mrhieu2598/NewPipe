package org.schabi.newpipe.fragments.home;

import androidx.annotation.NonNull;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListInfo;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Wraps the locally computed "recommended for you" items into a {@link ListInfo},
 * so that they can be shown by a regular list fragment.
 */
public final class RecommendedInfo extends ListInfo<InfoItem> {
    static final String RECOMMENDED_URL = "https://www.youtube.com/";
    static final String RECOMMENDED_ID = "personal_recommended";

    public RecommendedInfo(final int serviceId,
                           @NonNull final String name,
                           @NonNull final List<InfoItem> items,
                           @NonNull final List<Throwable> errors) {
        super(serviceId, new ListLinkHandler(RECOMMENDED_URL, RECOMMENDED_URL, RECOMMENDED_ID,
                Collections.emptyList(), null), name);
        setRelatedItems(new ArrayList<>(items));
        for (final Throwable error : errors) {
            addError(error);
        }
    }
}
