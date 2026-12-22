package org.schabi.newpipe.fragments.home;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import org.schabi.newpipe.BaseFragment;
import org.schabi.newpipe.R;
import org.schabi.newpipe.error.ErrorUtil;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.fragments.list.BaseListInfoFragment;
import org.schabi.newpipe.fragments.list.kiosk.KioskFragment;
import org.schabi.newpipe.util.KioskTranslator;
import org.schabi.newpipe.util.ServiceHelper;
import org.schabi.newpipe.util.ThemeHelper;

/**
 * YouTube-like home page: a row of topic chips on top
 * ("All", "Music", "Gaming", ...) and the matching list below.
 * "All" shows the {@link RecommendedFragment}, the other chips show the kiosks of the service.
 */
public class HomeFragment extends BaseFragment {
    private static final String KEY_SELECTED = "home_selected_chip";
    private static final String CHIP_ALL = "__all__";
    private static final String CONTENT_TAG = "home_content";
    private static final String TOPIC_PREFIX = "topic:";
    private static final String KIOSK_LIVE = "live";

    private ChipGroup chipGroup;
    private String selectedKey = CHIP_ALL;
    private int serviceId;

    @Override
    public View onCreateView(@NonNull final LayoutInflater inflater,
                             @Nullable final ViewGroup container,
                             @Nullable final Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    protected void initViews(final View rootView, final Bundle savedInstanceState) {
        super.initViews(rootView, savedInstanceState);
        serviceId = ServiceHelper.getSelectedServiceId(requireContext());
        if (savedInstanceState != null) {
            selectedKey = savedInstanceState.getString(KEY_SELECTED, CHIP_ALL);
        }

        chipGroup = rootView.findViewById(R.id.home_chips);
        buildChips(LayoutInflater.from(requireContext()));

        final boolean hasContent = getChildFragmentManager()
                .findFragmentByTag(CONTENT_TAG) != null;
        if (!hasContent) {
            showContent(selectedKey);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_SELECTED, selectedKey);
    }

    @Override
    public void onDestroyView() {
        chipGroup = null;
        super.onDestroyView();
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Chips
    //////////////////////////////////////////////////////////////////////////*/

    private void buildChips(final LayoutInflater inflater) {
        chipGroup.removeAllViews();
        chipGroup.setSingleSelection(true);
        chipGroup.setSelectionRequired(true);

        addChip(inflater, CHIP_ALL, getString(R.string.home_chip_all));

        // YouTube removed its trending pages, so topics are video searches
        final String[] labels = getResources().getStringArray(R.array.home_topic_labels);
        final String[] queries = getResources().getStringArray(R.array.home_topic_queries);
        for (int i = 0; i < labels.length && i < queries.length; i++) {
            addChip(inflater, TOPIC_PREFIX + queries[i], labels[i]);
        }

        // the live kiosk still works
        try {
            final KioskList kioskList = NewPipe.getService(serviceId).getKioskList();
            if (kioskList.getAvailableKiosks().contains(KIOSK_LIVE)) {
                addChip(inflater, KIOSK_LIVE,
                        KioskTranslator.getTranslatedKioskName(KIOSK_LIVE, requireContext()));
            }
        } catch (final ExtractionException e) {
            ErrorUtil.showUiErrorSnackbar(this, "Loading home chips", e);
        }
    }

    private void addChip(final LayoutInflater inflater, final String key, final String text) {
        final Chip chip = (Chip) inflater.inflate(R.layout.chip, chipGroup, false);
        chip.setText(text);
        chip.setTag(key);
        chip.setCheckable(true);
        chip.setCheckedIconVisible(false);
        chip.setChecked(key.equals(selectedKey));
        styleChip(chip);
        chip.setOnClickListener(v -> {
            if (key.equals(selectedKey)) {
                // Tapping the selected chip again reloads, like on YouTube
                final Fragment current = getChildFragmentManager()
                        .findFragmentByTag(CONTENT_TAG);
                if (current instanceof BaseListInfoFragment) {
                    ((BaseListInfoFragment<?, ?>) current).startLoading(true);
                }
                chip.setChecked(true);
                return;
            }
            selectedKey = key;
            showContent(key);
        });
        chipGroup.addView(chip);
    }

    // YouTube chip colors: selected = inverted, others = soft grey
    private void styleChip(final Chip chip) {
        final boolean light = ThemeHelper.isLightThemeSelected(requireContext());
        final int[][] states = {{android.R.attr.state_checked}, {}};
        final int selectedBg = light ? 0xFF0F0F0F : 0xFFF1F1F1;
        final int selectedText = light ? 0xFFFFFFFF : 0xFF0F0F0F;
        final int normalBg = light ? 0xFFF2F2F2 : 0xFF272727;
        final int normalText = light ? 0xFF0F0F0F : 0xFFF1F1F1;
        chip.setChipBackgroundColor(new ColorStateList(states, new int[]{selectedBg, normalBg}));
        chip.setTextColor(new ColorStateList(states, new int[]{selectedText, normalText}));
        chip.setChipStrokeWidth(0f);
    }

    private void showContent(final String key) {
        final Fragment fragment;
        try {
            if (CHIP_ALL.equals(key)) {
                fragment = RecommendedFragment.getInstance(serviceId);
            } else if (key.startsWith(TOPIC_PREFIX)) {
                fragment = TopicFragment.getInstance(serviceId,
                        key.substring(TOPIC_PREFIX.length()));
            } else {
                fragment = KioskFragment.getInstance(serviceId, key);
            }
        } catch (final Exception e) {
            ErrorUtil.showUiErrorSnackbar(this, "Opening home content " + key, e);
            return;
        }
        if (fragment instanceof BaseFragment) {
            // do not let the child change the toolbar title
            ((BaseFragment) fragment).useAsFrontPage(true);
        }
        getChildFragmentManager().beginTransaction()
                .replace(R.id.home_content, fragment, CONTENT_TAG)
                .commitAllowingStateLoss();
    }
}
