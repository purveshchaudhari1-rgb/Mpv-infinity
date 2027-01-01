/*
 * SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 *
 * Copyright (c) 2026 ZHINFINITY. Mpv∞ Covered Code.
 * See LICENSE for terms.
 */

package app.infinity.mpvz.ui.browser

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import app.infinity.mpvz.ui.theme.browserGlassSceneSource
import android.annotation.SuppressLint
import android.content.res.Configuration
import app.infinity.mpvz.ui.theme.BrowserGlassSurface
import app.infinity.mpvz.ui.theme.rememberBrowserGlassMotionAllowed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import app.infinity.mpvz.R
import app.infinity.mpvz.preferences.AppearancePreferences
import app.infinity.mpvz.preferences.MediaServerPreferences
import app.infinity.mpvz.preferences.MusicSourceProvider
import app.infinity.mpvz.preferences.preference.collectAsState
import app.infinity.mpvz.presentation.Screen
import app.infinity.mpvz.ui.browser.folderlist.FolderListScreen
import app.infinity.mpvz.ui.browser.music.MusicLibraryContent
import app.infinity.mpvz.ui.browser.networkstreaming.NetworkStreamingScreen
import app.infinity.mpvz.ui.browser.playlist.PlaylistScreen
import app.infinity.mpvz.ui.browser.recentlyplayed.RecentlyPlayedScreen
import app.infinity.mpvz.ui.icons.Icon
import app.infinity.mpvz.ui.icons.Icons
import app.infinity.mpvz.ui.theme.AppMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Serializable
object MainScreen : Screen {
  internal enum class MainTab {
    HOME,
    MUSIC,
    RECENTS,
    PLAYLISTS,
    NETWORK,
    JELLYFIN,
    NAVIDROME,
    AUDIOBOOKS,
    PROFILE,
    BROWSER,
  }

  // Use a companion object to store state more persistently
  private var persistentSelectedTab: MainTab = MainTab.HOME

  /**
   * Update selection state and navigation bar visibility
   * This method should be called whenever selection changes
   */
  fun updateSelectionState(
    isInSelectionMode: Boolean,
    isOnlyVideosSelected: Boolean,
    selectionManager: Any?,
  ) {
    NavigationBarState.updateSelectionState(
      inSelectionMode = isInSelectionMode,
      onlyVideos = isOnlyVideosSelected,
    )
  }

  /**
   * Update permission state to control FAB visibility
   */
  fun updatePermissionState(isDenied: Boolean) {
    NavigationBarState.updatePermissionState(isDenied)
  }

  /**
   * Get current permission denied state
   */
  fun getPermissionDeniedState(): Boolean = NavigationBarState.isPermissionDenied

  /**
   * Update bottom navigation bar visibility based on floating bottom bar state
   */
  fun updateBottomBarVisibility(shouldShow: Boolean) {
    NavigationBarState.updateBottomBarVisibility(shouldShow)
  }

  @SuppressLint("ComposableNaming")
  @Composable
  override fun Content() {
    val appearancePreferences = koinInject<AppearancePreferences>()
    val mediaServerPreferences = koinInject<MediaServerPreferences>()
    val showHomeTab by appearancePreferences.showHomeTab.collectAsState()
    val showMusicTab by appearancePreferences.showMusicTab.collectAsState()
    val liquidGlassSurfacesForBrowser by appearancePreferences.liquidGlassSurfaces.collectAsState()
    val showRecentsTab by appearancePreferences.showRecentsTab.collectAsState()
    val showNetworkTab by appearancePreferences.showNetworkTab.collectAsState()
    val showJellyfinTab by appearancePreferences.showJellyfinTab.collectAsState()
    val showNavidromeTab by appearancePreferences.showNavidromeTab.collectAsState()
    val showAudiobooksTab by appearancePreferences.showAudiobooksTab.collectAsState()
    val showProfileTab by appearancePreferences.showProfileTab.collectAsState()
    val musicSourceProvider by mediaServerPreferences.musicSourceProvider.collectAsState()
    // Selection actions replace the navigation pill instead of stacking above it; OR-ing the
    // live selection flag keeps the pill hidden even if another screen's bottom-bar visibility
    // update reset shouldHideNavigationBar while a long-press selection is active.
    val hideNavigationBar = NavigationBarState.shouldHideNavigationBar || NavigationBarState.isInSelectionMode
    val isPermissionDenied = NavigationBarState.isPermissionDenied
    val isDualPaneFolderSelected = NavigationBarState.isDualPaneFolderSelected
    val isMiniPlayerVisible = NavigationBarState.isMiniPlayerVisible

    val visibleTabs =
      remember(
        showHomeTab,
        showMusicTab,
        showRecentsTab,
        showNetworkTab,
        showJellyfinTab,
        showNavidromeTab,
        showAudiobooksTab,
        showProfileTab,
      ) {
        buildList {
          if (showHomeTab) add(MainTab.HOME)
          if (showMusicTab) add(MainTab.MUSIC)
          if (showJellyfinTab) add(MainTab.JELLYFIN)
          if (showNavidromeTab) add(MainTab.NAVIDROME)
          if (showAudiobooksTab) add(MainTab.AUDIOBOOKS)
          if (showProfileTab) add(MainTab.PROFILE)
          add(MainTab.BROWSER)
        }
      }

    // Track whether the floating pill nav bar is on screen so the mini player can
    // sit at the very bottom when navigating to screens without it.
    DisposableEffect(Unit) {
      onDispose {
        NavigationBarState.isNavBarVisible = false
      }
    }
    SideEffect {
      NavigationBarState.isNavBarVisible = !hideNavigationBar && visibleTabs.isNotEmpty() && !isPermissionDenied
    }

    val coroutineScope = rememberCoroutineScope()

    val initialPageIndex =
      remember(visibleTabs) {
        visibleTabs.indexOf(persistentSelectedTab).coerceAtLeast(0)
      }

    val pagerState =
      rememberPagerState(
        initialPage = initialPageIndex,
        pageCount = { visibleTabs.size },
      )
    val pageStateHolder = rememberSaveableStateHolder()
    var tabNavigationJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(pagerState, visibleTabs) {
      tabNavigationJob?.cancelAndJoin()
      tabNavigationJob = null
      if (visibleTabs.isEmpty()) {
        persistentSelectedTab = MainTab.HOME
        return@LaunchedEffect
      }

      val restorePage = visibleTabs.indexOf(persistentSelectedTab).takeIf { it >= 0 } ?: 0
      val isRestorePageSettled =
        pagerState.settledPage == restorePage &&
          pagerState.currentPage == restorePage &&
          pagerState.currentPageOffsetFraction == 0f
      if (!isRestorePageSettled && !pagerState.isScrollInProgress) {
        pagerState.scrollToPage(restorePage)
      }

      snapshotFlow { pagerState.settledPage }
        .collect { page ->
          visibleTabs.getOrNull(page)?.let { settledTab ->
            persistentSelectedTab = settledTab
            if (settledTab != MainTab.HOME) {
              NavigationBarState.isDualPaneFolderSelected = false
            }
          }
        }
    }

    val targetPage = pagerState.targetPage.coerceIn(0, (visibleTabs.size - 1).coerceAtLeast(0))
    val selectedTab = visibleTabs.getOrNull(targetPage) ?: visibleTabs.firstOrNull() ?: MainTab.HOME

    val onTabSelected: (MainScreen.MainTab) -> Unit = { tab ->
      val targetIndex = visibleTabs.indexOf(tab)
      val isAlreadySettled =
        targetIndex >= 0 &&
          pagerState.settledPage == targetIndex &&
          !pagerState.isScrollInProgress &&
          pagerState.currentPageOffsetFraction == 0f
      if (targetIndex >= 0) {
        tabNavigationJob?.cancel()
        if (!isAlreadySettled) {
            tabNavigationJob =
            coroutineScope.launch {
              // The lens is independent of destination composition. Give it one
              // frame before a distant page can initialise heavy view-model/list UI.
              withFrameNanos { }
              if (kotlin.math.abs(targetIndex - pagerState.settledPage) > 1) {
                // Animating across three or more pages composes every page in between
                // (Jellyfin, Navidrome, library lists), which made distant tab switches
                // crawl. Far tabs switch instantly; neighbours still glide.
                pagerState.scrollToPage(targetIndex)
              } else {
                pagerState.animateScrollToPage(
                  page = targetIndex,
                  animationSpec =
                    spring(
                      dampingRatio = Spring.DampingRatioNoBouncy,
                      stiffness = Spring.StiffnessMedium,
                    ),
                )
              }
            }
        }
      }
    }

    val pagerFlingBehavior =
      androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
        state = pagerState,
        snapPositionalThreshold = 0.2f,
        snapAnimationSpec =
          spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
          ),
      )

    val mainNavBar = @Composable { modifier: Modifier ->
      ExpressivePillNavigationBar(
        visibleTabs = visibleTabs,
        selectedTab = selectedTab,
        onTabSelected = onTabSelected,
        pagerState = pagerState,
        modifier = modifier,
      )
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current

    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    val isTablet = configuration.smallestScreenWidthDp >= 600
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // On portrait phones the edge-to-edge mini player sits above the pill nav bar,
    // so screens/FABs must clear it.
    val miniPlayerNavClearance = if (isMiniPlayerVisible && isPortrait && !isTablet) 96.dp else 0.dp
    val contentBottomPadding = remember(miniPlayerNavClearance) { 88.dp + miniPlayerNavClearance }
    val context = androidx.compose.ui.platform.LocalContext.current
    val jellyfinViewModel: app.infinity.mpvz.ui.browser.jellyfin.JellyfinViewModel =
      androidx.lifecycle.viewmodel.compose.viewModel(
        key = "main-jellyfin",
        factory =
          app.infinity.mpvz.ui.browser.jellyfin.JellyfinViewModel.factory(
            context.applicationContext as android.app.Application,
          ),
      )
    val sharedMusicJellyfinViewModel: app.infinity.mpvz.ui.browser.jellyfin.JellyfinViewModel =
      androidx.lifecycle.viewmodel.compose.viewModel(
        key = "shared-music-jellyfin",
        factory =
          app.infinity.mpvz.ui.browser.jellyfin.JellyfinViewModel.factory(
            context.applicationContext as android.app.Application,
          ),
      )
    val navidromeViewModel: app.infinity.mpvz.ui.browser.navidrome.NavidromeViewModel =
      androidx.lifecycle.viewmodel.compose.viewModel(
        factory =
          app.infinity.mpvz.ui.browser.navidrome.NavidromeViewModel.factory(
            context.applicationContext as android.app.Application,
          ),
      )

    // Record only browser content, never a parent containing its own navigation lenses.
    app.infinity.mpvz.ui.theme.BrowserGlassSceneHost(
      enabled = liquidGlassSurfacesForBrowser && !hideNavigationBar && visibleTabs.isNotEmpty() && !isPermissionDenied,
    ) {
    Scaffold(
      modifier = Modifier.fillMaxSize(),
    ) { paddingValues ->
      app.infinity.mpvz.ui.theme.BrowserGlassRouteContentHost(
        enabled = liquidGlassSurfacesForBrowser,
        routeContent = {
        if (visibleTabs.isEmpty()) {
          CompositionLocalProvider(
            LocalNavigationBarHeight provides contentBottomPadding,
            LocalMainNavigationBar provides mainNavBar,
          ) {
            FolderListScreen.Content()
          }
        } else {
          CompositionLocalProvider(
            LocalNavigationBarHeight provides contentBottomPadding,
            LocalMainNavigationBar provides mainNavBar,
          ) {
            HorizontalPager(
              state = pagerState,
              modifier = Modifier.fillMaxSize(),
              beyondViewportPageCount = 1,
              flingBehavior = pagerFlingBehavior,
              userScrollEnabled = !isPermissionDenied,
            ) { page ->
              val tab = visibleTabs.getOrNull(page) ?: return@HorizontalPager
              // Pages past the viewport window are disposed, which threw away scroll position,
              // the selected music tab and search text, so returning to a tab looked like a
              // refresh. Saveable state keeps them alive for as long as the browser lives.
              pageStateHolder.SaveableStateProvider(tab.name) {
              when (tab) {
                MainTab.HOME -> FolderListScreen.Content()
                MainTab.MUSIC -> when (musicSourceProvider) {
                  MusicSourceProvider.LOCAL -> MusicLibraryContent()
                  MusicSourceProvider.JELLYFIN ->
                    app.infinity.mpvz.ui.browser.jellyfin.JellyfinContent(
                      viewModel = sharedMusicJellyfinViewModel,
                      isMusicOnlyMode = true,
                    )
                  MusicSourceProvider.NAVIDROME ->
                    app.infinity.mpvz.ui.browser.navidrome.NavidromeContent(
                      viewModel = navidromeViewModel,
                      isMusicOnlyMode = true,
                    )
                }
                MainTab.RECENTS -> RecentlyPlayedScreen.Content()
                MainTab.PLAYLISTS -> PlaylistScreen.Content()
                MainTab.NETWORK -> NetworkStreamingScreen.Content()
                MainTab.JELLYFIN -> app.infinity.mpvz.ui.browser.jellyfin.JellyfinContent(viewModel = jellyfinViewModel)
                MainTab.NAVIDROME -> app.infinity.mpvz.ui.browser.navidrome.NavidromeContent(viewModel = navidromeViewModel)
                MainTab.AUDIOBOOKS -> app.infinity.mpvz.ui.browser.audiobooks.AudiobookLibraryScreen.Content()
                MainTab.PROFILE -> app.infinity.mpvz.ui.browser.profile.ProfileScreen.Content()
                MainTab.BROWSER -> WebBrowserContent()
              }
              }
            }
          }
        }

        // Browser source ends here; navigation cannot capture itself.

        },
        navigationContent = {
        // Animated bottom navigation bar with slide animations
        AnimatedVisibility(
          visible = !hideNavigationBar && visibleTabs.isNotEmpty() && !isPermissionDenied,
          enter =
            slideInVertically(
              animationSpec =
                spring(
                  dampingRatio = AppMotion.Spatial.ExpressiveDp.dampingRatio,
                  stiffness = AppMotion.Spatial.ExpressiveDp.stiffness,
                ),
              initialOffsetY = { fullHeight -> fullHeight * 2 },
            ) + fadeIn(),
          exit =
            slideOutVertically(
              animationSpec =
                spring(
                  dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                  stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
                ),
              targetOffsetY = { fullHeight -> fullHeight * 2 },
            ) + fadeOut(),
          modifier =
            Modifier
              .fillMaxWidth()
              .align(Alignment.BottomStart)
              .navigationBarsPadding()
              .padding(bottom = 12.dp),
        ) {
          BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val containerWidth = maxWidth
            val density = LocalDensity.current
            var measuredWidthDp by remember { mutableStateOf(220.dp) }
            val isDualPaneActive = isDualPaneFolderSelected && selectedTab == MainTab.HOME
            val isMiniPlaye
