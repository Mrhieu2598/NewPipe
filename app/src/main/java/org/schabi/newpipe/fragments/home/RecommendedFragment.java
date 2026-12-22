package org.schabi.newpipe.fragments.home;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.R;
import org.schabi.newpipe.database.feed.model.FeedGroupEntity;
import org.schabi.newpipe.database.stream.StreamStatisticsEntry;
import org.schabi.newpipe.database.stream.StreamWithState;
import org.schabi.newpipe.database.stream.model.StreamEntity;
import org.schabi.newpipe.error.UserAction;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.kiosk.KioskInfo;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.fragments.list.BaseListInfoFragment;
import org.schabi.newpipe.info_list.ItemViewMode;
import org.schabi.newpipe.local.feed.FeedDatabaseManager;
import org.schabi.newpipe.local.history.HistoryRecordManager;
import org.schabi.newpipe.util.ExtractorHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;

/**
 * "Recommended for you": a home feed built on the device, YouTube style.
 * <ul>
 *     <li>videos related to what was watched recently (from the watch history)</li>
 *     <li>new videos from subscribed channels (from the local feed database)</li>
 *     <li>falls back to a trending kiosk when there is no history and no subscriptions</li>
 * </ul>
 * Nothing is sent anywhere: the history never leaves the device, only the usual
 * "load this video" requests are made for the seed videos.
 */
public class RecommendedFragment extends BaseListInfoFragment<InfoItem, RecommendedInfo> {
    /** How many recently watched videos are used as seeds. */
    private static final int MAX_SEEDS = 8;
    /** How many related videos are taken from each seed. */
    private static final int MAX_RELATED_PER_SEED = 8;
    /** How many subscription videos are mixed in. */
    private static final int MAX_FEED_ITEMS = 40;
    private static final int MAX_TOTAL = 120;

    public static RecommendedFragment getInstance(final int serviceId) {
        final RecommendedFragment instance = new RecommendedFragment();
        instance.setInitialData(serviceId, RecommendedInfo.RECOMMENDED_URL, "");
        return instance;
    }

    public RecommendedFragment() {
        super(UserAction.REQUESTED_KIOSK);
    }

    @Override
    public View onCreateView(@NonNull final LayoutInflater inflater,
                             @Nullable final ViewGroup container,
                             @Nullable final Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_related_items, container, false);
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Loading
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    protected Single<RecommendedInfo> loadResult(final boolean forceLoad) {
        final Context context = requireContext().getApplicationContext();
        final int sid = serviceId;
        final String title = context.getString(R.string.home_chip_all);

        final Single<List<StreamStatisticsEntry>> historySingle =
                new HistoryRecordManager(context).getStreamStatistics()
                        .firstOrError()
                        .map(list -> (List<StreamStatisticsEntry>) new ArrayList<>(list))
                        .onErrorReturnItem(Collections.emptyList());

        final Single<List<StreamWithState>> feedSingle =
                new FeedDatabaseManager(context)
                        .getStreams(FeedGroupEntity.GROUP_ALL_ID, false, true, false)
                        .defaultIfEmpty(Collections.emptyList())
                        .onErrorReturnItem(Collections.emptyList());

        return Single.zip(historySingle, feedSingle, Pair::new)
                .flatMap(pair -> buildRecommendations(sid, title, forceLoad,
                        pair.first, pair.second))
                .subscribeOn(Schedulers.io());
    }

    private Single<RecommendedInfo> buildRecommendations(
            final int sid,
            final String title,
            final boolean forceLoad,
            final List<StreamStatisticsEntry> history,
            final List<StreamWithState> feed) {

        // Everything already watched is not recommended again
        final Set<String> watchedUrls = new HashSet<>();
        for (final StreamStatisticsEntry entry : history) {
            watchedUrls.add(entry.getStreamEntity().getUrl());
        }

        // Most recently watched first, only for the current service
        final List<StreamStatisticsEntry> recent = new ArrayList<>();
        for (final StreamStatisticsEntry entry : history) {
            if (entry.getStreamEntity().getServiceId() == sid) {
                recent.add(entry);
            }
        }
        Collections.sort(recent, Comparator.comparing(
                StreamStatisticsEntry::getLatestAccessDate).reversed());
        final List<StreamEntity> seeds = new ArrayList<>();
        for (int i = 0; i < recent.size() && seeds.size() < MAX_SEEDS; i++) {
            seeds.add(recent.get(i).getStreamEntity());
        }

        // New videos from subscriptions (already newest first)
        final List<InfoItem> feedItems = new ArrayList<>();
        for (final StreamWithState s : feed) {
            if (feedItems.size() >= MAX_FEED_ITEMS) {
                break;
            }
            if (s.getStream().getServiceId() == sid
                    && !watchedUrls.contains(s.getStream().getUrl())) {
                feedItems.add(s.getStream().toStreamInfoItem());
            }
        }

        final List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        return Observable.fromIterable(seeds)
                .flatMapSingle(seed -> ExtractorHelper
                        .getStreamInfo(seed.getServiceId(), seed.getUrl(), forceLoad)
                        .subscribeOn(Schedulers.io())
                        .map(info -> relatedOf(info, watchedUrls))
                        .onErrorReturn(throwable -> {
                            errors.add(throwable);
                            return Collections.emptyList();
                        }))
                .toList()
                .flatMap(relatedLists -> {
                    final List<InfoItem> mixed = mix(relatedLists, feedItems);
                    if (!mixed.isEmpty()) {
                        // Errors of single seeds are not shown, the feed still works
                        return Single.just(new RecommendedInfo(sid, title, mixed,
                                Collections.emptyList()));
                    }
                    return fallbackKiosk(sid, title, forceLoad, errors);
                });
    }

    private static List<InfoItem> relatedOf(final StreamInfo info,
                                            final Set<String> watchedUrls) {
        final List<InfoItem> result = new ArrayList<>();
        for (final InfoItem item : info.getRelatedItems()) {
            if (result.size() >= MAX_RELATED_PER_SEED) {
                break;
            }
            if (item instanceof StreamInfoItem && !watchedUrls.contains(item.getUrl())) {
                result.add(item);
            }
        }
        return result;
    }

    /**
     * Interleaves related videos (round robin over the seeds, so that the most recently
     * watched topics come first) with videos from subscriptions, without duplicates.
     */
    private static List<InfoItem> mix(final List<List<InfoItem>> relatedLists,
                                      final List<InfoItem> feedItems) {
        final List<InfoItem> related = new ArrayList<>();
        int index = 0;
        boolean added = true;
        while (added) {
            added = false;
            for (final List<InfoItem> list : relatedLists) {
                if (index < list.size()) {
                    related.add(list.get(index));
                    added = true;
                }
            }
            index++;
        }

        // Light shuffle so that the home page changes on every refresh
        final Random random = new Random();
        for (int i = 0; i + 1 < related.size(); i += 2) {
            if (random.nextBoolean()) {
                Collections.swap(related, i, i + 1);
            }
        }

        final Map<String, InfoItem> result = new LinkedHashMap<>();
        int r = 0;
        int f = 0;
        while ((r < related.size() || f < feedItems.size()) && result.size() < MAX_TOTAL) {
            // two recommendations, then one video from subscriptions
            for (int k = 0; k < 2 && r < related.size(); k++, r++) {
                final InfoItem item = related.get(r);
                if (!result.containsKey(item.getUrl())) {
                    result.put(item.getUrl(), item);
                }
            }
            if (f < feedItems.size()) {
                final InfoItem item = feedItems.get(f++);
                if (!result.containsKey(item.getUrl())) {
                    result.put(item.getUrl(), item);
                }
            }
        }
        return new ArrayList<>(result.values());
    }

    private static Single<RecommendedInfo> fallbackKiosk(final int sid,
                                                         final String title,
                                                         final boolean forceLoad,
                                                         final List<Throwable> errors) {
        return Single.fromCallable(() -> {
            final KioskList kioskList = NewPipe.getService(sid).getKioskList();
            String kioskId = kioskList.getDefaultKioskId();
            for (final String id : HomeFragment.orderedKiosks(kioskList)) {
                if (id.startsWith("trending")) {
                    kioskId = id;
                    break;
                }
            }
            return kioskList.getListLinkHandlerFactoryByType(kioskId).fromId(kioskId).getUrl();
        }).flatMap(kioskUrl -> ExtractorHelper.getKioskInfo(sid, kioskUrl, forceLoad))
                .map((KioskInfo kioskInfo) -> new RecommendedInfo(sid, title,
                        new ArrayList<InfoItem>(kioskInfo.getRelatedItems()), errors));
    }

    @Override
    protected Single<ListExtractor.InfoItemsPage<InfoItem>> loadMoreItemsLogic() {
        return Single.fromCallable(ListExtractor.InfoItemsPage::emptyPage);
    }

    /*//////////////////////////////////////////////////////////////////////////
    // UI
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public void setTitle(final String title) {
        // The home tab keeps its own title
    }

    @Override
    public void onCreateOptionsMenu(@NonNull final Menu menu,
                                    @NonNull final MenuInflater inflater) {
        // No extra menu entries for the home feed
    }

    @Override
    protected ItemViewMode getItemViewMode() {
        final ItemViewMode mode = super.getItemViewMode();
        return mode == ItemViewMode.GRID ? ItemViewMode.GRID : ItemViewMode.CARD;
    }

    private static final class Pair {
        final List<StreamStatisticsEntry> first;
        final List<StreamWithState> second;

        Pair(final List<StreamStatisticsEntry> first, final List<StreamWithState> second) {
            this.first = first;
            this.second = second;
        }
    }
}
