/*
 * SPDX-FileCopyrightText: 2017-2024 NewPipe contributors <https://newpipe.net>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.fragments.list.kiosk;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;

import com.evernote.android.state.State;

import org.schabi.newpipe.R;
import org.schabi.newpipe.error.ErrorInfo;
import org.schabi.newpipe.error.UserAction;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskInfo;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.services.media_ccc.extractors.MediaCCCLiveStreamKiosk;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.fragments.list.BaseListInfoFragment;
import org.schabi.newpipe.util.ExtractorHelper;
import org.schabi.newpipe.util.KioskTranslator;
import org.schabi.newpipe.util.Localization;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import io.reactivex.rxjava3.core.Single;

public class KioskFragment extends BaseListInfoFragment<StreamInfoItem, KioskInfo> {
    private static final String PREF_LIVE_FILTER = "youtube_live_filter_prefs";
    private static final String KEY_LIVE_CATEGORY = "live_category";
    private static final String KEY_LIVE_CUSTOM = "live_custom_keyword";

    private static final String CATEGORY_ALL = "All Live";
    private static final String CATEGORY_SONGS = "Songs";
    private static final String CATEGORY_NEWS = "News";
    private static final String CATEGORY_TALKS = "Talks";
    private static final String CATEGORY_MOVIES = "Movies";
    private static final String CATEGORY_CUSTOM = "Custom...";

    private static final String[] LIVE_CATEGORIES = {
            CATEGORY_ALL, CATEGORY_SONGS, CATEGORY_NEWS, CATEGORY_TALKS, CATEGORY_MOVIES,
            CATEGORY_CUSTOM
    };

    private static final String[] SONG_KEYWORDS = {
            "song", "songs", "music", "lofi", "lo-fi", "radio", "beats", "gaana",
            "dj", "remix", "bhajan", "aarti", "kirtan", "acoustic", "concert",
            "गाणी", "संगीत", "भजन"
    };
    private static final String[] NEWS_KEYWORDS = {
            "news", "live tv", "breaking", "bulletin", "headline", "journal",
            "press", "samachar", "batmya", "समाचार", "बातम्या", "खबर", "न्यूज़"
    };
    private static final String[] TALKS_KEYWORDS = {
            "talk", "talks", "podcast", "interview", "debate", "discussion",
            "q&a", "ama", "fireside", "panel", "show", "चर्चा"
    };
    private static final String[] MOVIES_KEYWORDS = {
            "movie", "movies", "cinema", "film", "films", "trailer", "premiere",
            "picture", "चित्रपट", "सिनेमा"
    };

    private static final Pattern ASCII_WORD_PATTERN = Pattern.compile("[a-z0-9]+");

    @State
    String kioskId = "";
    String kioskTranslatedName;
    @State
    ContentCountry contentCountry;

    @State
    ArrayList<StreamInfoItem> rawLiveItems = new ArrayList<>();
    @State
    String selectedLiveCategory = CATEGORY_ALL;
    @State
    String customLiveKeyword = "";

    private boolean spinnerInitialized = true;
    private boolean filterEmptyStateActive = false;
    @Nullable
    private AlertDialog customKeywordDialog;

    /*//////////////////////////////////////////////////////////////////////////
    // Views
    //////////////////////////////////////////////////////////////////////////*/

    public static KioskFragment getInstance(final int serviceId) throws ExtractionException {
        return getInstance(serviceId, NewPipe.getService(serviceId)
                .getKioskList().getDefaultKioskId());
    }

    public static KioskFragment getInstance(final int serviceId, final String kioskId)
            throws ExtractionException {
        final KioskFragment instance = new KioskFragment();
        final StreamingService service = NewPipe.getService(serviceId);
        final ListLinkHandlerFactory kioskLinkHandlerFactory = service.getKioskList()
                .getListLinkHandlerFactoryByType(kioskId);
        instance.setInitialData(serviceId,
                kioskLinkHandlerFactory.fromId(kioskId).getUrl(), kioskId);
        instance.kioskId = kioskId;
        return instance;
    }

    public KioskFragment() {
        super(UserAction.REQUESTED_KIOSK);
    }

    /*//////////////////////////////////////////////////////////////////////////
    // LifeCycle
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        kioskTranslatedName = KioskTranslator.getTranslatedKioskName(kioskId, activity);
        name = kioskTranslatedName;
        if (contentCountry == null) {
            contentCountry = Localization.getPreferredContentCountry(requireContext());
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!Localization.getPreferredContentCountry(requireContext()).equals(contentCountry)) {
            reloadContent();
        }
        if (useAsFrontPage && activity != null) {
            try {
                setTitle(kioskTranslatedName);
            } catch (final Exception e) {
                showSnackBarError(new ErrorInfo(e, UserAction.UI_ERROR, "Setting kiosk title"));
            }
        }
    }

    @Override
    public View onCreateView(@NonNull final LayoutInflater inflater,
                             @Nullable final ViewGroup container,
                             @Nullable final Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_kiosk, container, false);
    }

    @Override
    public void onViewCreated(@NonNull final View rootView,
                              @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(rootView, savedInstanceState);
        setupLiveFilterSpinner(rootView);
        if (isYouTubeLiveKiosk() && !rawLiveItems.isEmpty()) {
            applyLiveFilter();
        }
    }

    @Override
    public void onDestroyView() {
        if (customKeywordDialog != null) {
            customKeywordDialog.dismiss();
            customKeywordDialog = null;
        }
        super.onDestroyView();
    }

    private boolean isYouTubeLiveKiosk() {
        return serviceId == ServiceList.YouTube.getServiceId()
                && "live".equalsIgnoreCase(kioskId);
    }

    private String sanitizeCategory(@Nullable final String candidate) {
        if (candidate == null) {
            return CATEGORY_ALL;
        }
        for (final String category : LIVE_CATEGORIES) {
            if (category.equals(candidate)) {
                return category;
            }
        }
        return CATEGORY_ALL;
    }

    private void setupLiveFilterSpinner(@NonNull final View rootView) {
        final View filterBar = rootView.findViewById(R.id.live_filter_bar);
        final Spinner spinner = rootView.findViewById(R.id.live_filter_spinner);
        final View editButton = rootView.findViewById(R.id.live_filter_edit_button);
        if (filterBar == null || spinner == null) {
            return;
        }
        if (!isYouTubeLiveKiosk()) {
            filterBar.setVisibility(View.GONE);
            return;
        }
        filterBar.setVisibility(View.VISIBLE);

        final SharedPreferences prefs = requireContext()
                .getSharedPreferences(PREF_LIVE_FILTER, Context.MODE_PRIVATE);
        if (selectedLiveCategory == null || selectedLiveCategory.isEmpty()) {
            selectedLiveCategory = sanitizeCategory(
                    prefs.getString(KEY_LIVE_CATEGORY, CATEGORY_ALL));
        } else {
            selectedLiveCategory = sanitizeCategory(selectedLiveCategory);
        }
        if (customLiveKeyword == null || customLiveKeyword.isEmpty()) {
            customLiveKeyword = prefs.getString(KEY_LIVE_CUSTOM, "");
        }

        final ArrayAdapter<String> adapter = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item, LIVE_CATEGORIES);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);

        final int initialPos = indexOfCategory(selectedLiveCategory);
        spinnerInitialized = true;
        spinner.setSelection(initialPos, false);

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(final AdapterView<?> parent, final View view,
                                       final int position, final long id) {
                if (!spinnerInitialized) {
                    spinnerInitialized = true;
                    return;
                }
                final String choice = LIVE_CATEGORIES[position];
                if (CATEGORY_CUSTOM.equals(choice)) {
                    promptCustomLiveKeyword(prefs);
                } else if (!choice.equals(selectedLiveCategory)) {
                    selectedLiveCategory = choice;
                    prefs.edit().putString(KEY_LIVE_CATEGORY, choice).apply();
                    applyLiveFilter();
                }
            }

            @Override
            public void onNothingSelected(final AdapterView<?> parent) {
                // no-op
            }
        });

        if (editButton != null) {
            editButton.setVisibility(CATEGORY_CUSTOM.equals(selectedLiveCategory)
                    ? View.VISIBLE : View.GONE);
            editButton.setOnClickListener(v -> promptCustomLiveKeyword(prefs));
        }
    }

    private int indexOfCategory(@NonNull final String category) {
        for (int i = 0; i < LIVE_CATEGORIES.length; i++) {
            if (LIVE_CATEGORIES[i].equals(category)) {
                return i;
            }
        }
        return 0;
    }

    private void promptCustomLiveKeyword(@NonNull final SharedPreferences prefs) {
        if (customKeywordDialog != null && customKeywordDialog.isShowing()) {
            return;
        }
        final Context ctx = requireContext();
        final int horizontalPadding = (int) (16 * ctx.getResources().getDisplayMetrics().density);
        final int verticalPadding = (int) (12 * ctx.getResources().getDisplayMetrics().density);

        final EditText input = new EditText(ctx);
        input.setHint(R.string.live_filter_custom_hint);
        input.setText(customLiveKeyword);
        input.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);

        customKeywordDialog = new AlertDialog.Builder(ctx)
                .setTitle(R.string.live_filter_custom_title)
                .setView(input)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    customLiveKeyword = input.getText().toString().trim();
                    selectedLiveCategory = CATEGORY_CUSTOM;
                    prefs.edit()
                            .putString(KEY_LIVE_CATEGORY, CATEGORY_CUSTOM)
                            .putString(KEY_LIVE_CUSTOM, customLiveKeyword)
                            .apply();
                    syncSpinnerSelectionToCurrentCategory();
                    applyLiveFilter();
                })
                .setNegativeButton(android.R.string.cancel,
                        (dialog, which) -> syncSpinnerSelectionToCurrentCategory())
                .setOnCancelListener(dialog -> syncSpinnerSelectionToCurrentCategory())
                .setOnDismissListener(dialog -> customKeywordDialog = null)
                .create();
        customKeywordDialog.show();
    }

    private void syncSpinnerSelectionToCurrentCategory() {
        final View root = getView();
        if (root == null) {
            return;
        }
        final Spinner spinner = root.findViewById(R.id.live_filter_spinner);
        final View editButton = root.findViewById(R.id.live_filter_edit_button);
        if (editButton != null) {
            editButton.setVisibility(CATEGORY_CUSTOM.equals(selectedLiveCategory)
                    ? View.VISIBLE : View.GONE);
        }
        if (spinner == null) {
            return;
        }
        final int pos = indexOfCategory(selectedLiveCategory);
        if (spinner.getSelectedItemPosition() != pos) {
            spinnerInitialized = false;
            spinner.setSelection(pos, false);
        }
    }

    private void mergeLiveItems(@NonNull final List<? extends InfoItem> items,
                                final boolean replace) {
        final ArrayList<StreamInfoItem> next = replace
                ? new ArrayList<>()
                : new ArrayList<>(rawLiveItems);
        final Set<String> seenKeys = new HashSet<>();
        for (final StreamInfoItem existing : next) {
            final String key = itemDedupKey(existing);
            if (key != null) {
                seenKeys.add(key);
            }
        }
        for (final InfoItem item : items) {
            if (!(item instanceof StreamInfoItem)) {
                continue;
            }
            final StreamInfoItem streamItem = (StreamInfoItem) item;
            final String key = itemDedupKey(streamItem);
            if (key == null || seenKeys.add(key)) {
                next.add(streamItem);
            }
        }
        rawLiveItems = next;
    }

    @Nullable
    private String itemDedupKey(@NonNull final StreamInfoItem item) {
        if (!TextUtils.isEmpty(item.getUrl())) {
            return item.getUrl();
        }
        if (!TextUtils.isEmpty(item.getName())) {
            return item.getName() + "|" + item.getUploaderName();
        }
        return null;
    }

    private void applyLiveFilter() {
        if (!isYouTubeLiveKiosk() || infoListAdapter == null) {
            return;
        }
        final List<StreamInfoItem> filtered = new ArrayList<>();
        for (final StreamInfoItem item : rawLiveItems) {
            if (matchesLiveCategory(item)) {
                filtered.add(item);
            }
        }

        // Replace adapter contents cleanly without resetting scroll when possible.
        infoListAdapter.clearStreamItemList();
        infoListAdapter.addInfoItemList(filtered);

        if (filtered.isEmpty() && !rawLiveItems.isEmpty()) {
            filterEmptyStateActive = true;
            showEmptyState();
            setEmptyStateMessage(R.string.no_matching_live_streams);
        } else if (filterEmptyStateActive) {
            filterEmptyStateActive = false;
            hideLoading();
        }
    }

    private boolean matchesLiveCategory(@NonNull final StreamInfoItem item) {
        final String category = sanitizeCategory(selectedLiveCategory);
        if (CATEGORY_ALL.equals(category)) {
            return true;
        }
        final String text = ((item.getName() == null ? "" : item.getName()) + " "
                + (item.getUploaderName() == null ? "" : item.getUploaderName()))
                .toLowerCase(Locale.ROOT);
        switch (category) {
            case CATEGORY_SONGS:
                return matchesAnyKeyword(text, SONG_KEYWORDS);
            case CATEGORY_NEWS:
                return matchesAnyKeyword(text, NEWS_KEYWORDS);
            case CATEGORY_TALKS:
                return matchesAnyKeyword(text, TALKS_KEYWORDS);
            case CATEGORY_MOVIES:
                return matchesAnyKeyword(text, MOVIES_KEYWORDS);
            case CATEGORY_CUSTOM:
                if (TextUtils.isEmpty(customLiveKeyword) || customLiveKeyword.trim().isEmpty()) {
                    return true;
                }
                final String[] tokens = customLiveKeyword
                        .toLowerCase(Locale.ROOT)
                        .split("[,;\\s]+");
                return matchesAnyKeyword(text, tokens);
            default:
                return true;
        }
    }

    private boolean matchesAnyKeyword(@NonNull final String haystack,
                                      @NonNull final String... needles) {
        for (final String rawNeedle : needles) {
            final String needle = rawNeedle.trim();
            if (needle.isEmpty()) {
                continue;
            }
            if (ASCII_WORD_PATTERN.matcher(needle).matches()) {
                final Pattern boundary = Pattern.compile(
                        "\\b" + Pattern.quote(needle) + "\\b",
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CASE);
                if (boundary.matcher(haystack).find()) {
                    return true;
                }
            } else if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Menu
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public void onCreateOptionsMenu(@NonNull final Menu menu,
                                    @NonNull final MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        final ActionBar supportActionBar = activity.getSupportActionBar();
        if (supportActionBar != null && useAsFrontPage) {
            supportActionBar.setDisplayHomeAsUpEnabled(false);
        }
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Load and handle
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public Single<KioskInfo> loadResult(final boolean forceReload) {
        contentCountry = Localization.getPreferredContentCountry(requireContext());
        return ExtractorHelper.getKioskInfo(serviceId, url, forceReload);
    }

    @Override
    public Single<ListExtractor.InfoItemsPage<StreamInfoItem>> loadMoreItemsLogic() {
        return ExtractorHelper.getMoreKioskItems(serviceId, url, currentNextPage);
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Contract
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public void handleResult(@NonNull final KioskInfo result) {
        super.handleResult(result);

        if (isYouTubeLiveKiosk() && result.getRelatedItems() != null) {
            mergeLiveItems(result.getRelatedItems(), /* replace= */ true);
            applyLiveFilter();
        }

        name = kioskTranslatedName;
        setTitle(kioskTranslatedName);
    }

    @Override
    public void handleResult(@NonNull final ListExtractor.InfoItemsPage<StreamInfoItem> result) {
        super.handleResult(result);

        if (isYouTubeLiveKiosk() && result.getItems() != null) {
            mergeLiveItems(result.getItems(), /* replace= */ false);
            applyLiveFilter();
        }
    }

    @Override
    public void showEmptyState() {
        super.showEmptyState();
        if (currentInfo != null
                && MediaCCCLiveStreamKiosk.KIOSK_ID.equals(currentInfo.getId())
                && ServiceList.MediaCCC.getServiceId() == currentInfo.getServiceId()) {
            setEmptyStateMessage(R.string.no_live_streams);
        }
    }
}