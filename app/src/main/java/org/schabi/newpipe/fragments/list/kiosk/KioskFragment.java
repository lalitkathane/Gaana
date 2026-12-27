/*
 * SPDX-FileCopyrightText: 2017-2024 NewPipe contributors <https://newpipe.net>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.fragments.list.kiosk;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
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
import java.util.List;
import java.util.Locale;

import io.reactivex.rxjava3.core.Single;

public class KioskFragment extends BaseListInfoFragment<StreamInfoItem, KioskInfo> {
    @State
    String kioskId = "";
    String kioskTranslatedName;
    @State
    ContentCountry contentCountry;

    private static final String PREF_LIVE_FILTER = "gaana_live_filter_prefs";
    private static final String KEY_LIVE_CATEGORY = "live_category";
    private static final String KEY_LIVE_CUSTOM = "live_custom_keyword";
    private static final String[] LIVE_CATEGORIES = {
            "All Live", "Songs", "News", "Talks", "Movies", "Custom..."
    };
    private List<StreamInfoItem> rawLiveItems = new ArrayList<>();
    private String selectedLiveCategory = "All Live";
    private String customLiveKeyword = "";
    private boolean spinnerInitialized = false;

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
        contentCountry = Localization.getPreferredContentCountry(requireContext());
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
    }

    private boolean isYouTubeLiveKiosk() {
        return serviceId == ServiceList.YouTube.getServiceId()
                && kioskId != null
                && kioskId.toLowerCase(Locale.ROOT).contains("live");
    }

    private void setupLiveFilterSpinner(@NonNull final View rootView) {
        final View filterBar = rootView.findViewById(R.id.live_filter_bar);
        final Spinner spinner = rootView.findViewById(R.id.live_filter_spinner);
        if (filterBar == null || spinner == null || !isYouTubeLiveKiosk()) {
            return;
        }
        filterBar.setVisibility(View.VISIBLE);

        final SharedPreferences prefs = requireContext()
                .getSharedPreferences(PREF_LIVE_FILTER, Context.MODE_PRIVATE);
        selectedLiveCategory = prefs.getString(KEY_LIVE_CATEGORY, "All Live");
        customLiveKeyword = prefs.getString(KEY_LIVE_CUSTOM, "");

        final ArrayAdapter<String> adapter = new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_item, LIVE_CATEGORIES);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);

        int initialPos = 0;
        for (int i = 0; i < LIVE_CATEGORIES.length; i++) {
            if (LIVE_CATEGORIES[i].equals(selectedLiveCategory)) {
                initialPos = i;
                break;
            }
        }
        spinner.setSelection(initialPos, false);
        spinnerInitialized = false;

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(final AdapterView<?> parent, final View view,
                                       final int position, final long id) {
                if (!spinnerInitialized) {
                    spinnerInitialized = true;
                    return;
                }
                final String choice = LIVE_CATEGORIES[position];
                if ("Custom...".equals(choice)) {
                    promptCustomLiveKeyword(prefs);
                } else {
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
    }

    private void promptCustomLiveKeyword(@NonNull final SharedPreferences prefs) {
        final EditText input = new EditText(requireContext());
        input.setHint("e.g. lofi, cricket, marathi news");
        input.setText(customLiveKeyword);
        new AlertDialog.Builder(requireContext())
                .setTitle("Custom Live Filter")
                .setView(input)
                .setPositiveButton("Apply", (dialog, which) -> {
                    customLiveKeyword = input.getText().toString().trim();
                    selectedLiveCategory = "Custom...";
                    prefs.edit()
                            .putString(KEY_LIVE_CATEGORY, "Custom...")
                            .putString(KEY_LIVE_CUSTOM, customLiveKeyword)
                            .apply();
                    applyLiveFilter();
                })
                .setNegativeButton("Cancel", null)
                .show();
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
        infoListAdapter.clearStreamItemList();
        infoListAdapter.addInfoItemList(filtered);
    }

    private boolean matchesLiveCategory(@NonNull final StreamInfoItem item) {
        if ("All Live".equals(selectedLiveCategory)) {
            return true;
        }
        final String text = ((item.getName() == null ? "" : item.getName()) + " "
                + (item.getUploaderName() == null ? "" : item.getUploaderName()))
                .toLowerCase(Locale.ROOT);
        switch (selectedLiveCategory) {
            case "Songs":
                return text.contains("song") || text.contains("music") || text.contains("lofi")
                        || text.contains("radio") || text.contains("beats") || text.contains("gaana");
            case "News":
                return text.contains("news") || text.contains("live tv") || text.contains("breaking")
                        || text.contains("bulletin") || text.contains("headline");
            case "Talks":
                return text.contains("talk") || text.contains("podcast") || text.contains("interview")
                        || text.contains("debate") || text.contains("discussion");
            case "Movies":
                return text.contains("movie") || text.contains("cinema") || text.contains("film")
                        || text.contains("trailer");
            case "Custom...":
                return customLiveKeyword.isEmpty()
                        || text.contains(customLiveKeyword.toLowerCase(Locale.ROOT));
            default:
                return true;
        }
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
            rawLiveItems = new ArrayList<>(result.getRelatedItems());
            applyLiveFilter();
        }

        name = kioskTranslatedName;
        setTitle(kioskTranslatedName);
    }

    @Override
    public void showEmptyState() {
        // show "no live streams" for live stream kiosk
        super.showEmptyState();
        if (MediaCCCLiveStreamKiosk.KIOSK_ID.equals(currentInfo.getId())
                && ServiceList.MediaCCC.getServiceId() == currentInfo.getServiceId()) {
            setEmptyStateMessage(R.string.no_live_streams);
        }
    }
}