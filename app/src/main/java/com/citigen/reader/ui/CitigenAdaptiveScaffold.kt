package com.citigen.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.background
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.modern.ModernTokens
import com.citigen.reader.ui.theme.AppThemePreset
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.ui.theme.SciFiPanelStrong
import kotlinx.coroutines.launch


/** Custom Material-style 24dp Telescope icon for the Science tab. */
private val TelescopeIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Telescope",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Optical tube angled upward
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(4.5f, 11.5f)
            lineTo(18.5f, 5.5f)
            lineTo(20.5f, 10.0f)
            lineTo(6.5f, 15.0f)
            close()
        }
        // Eyepiece
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(3.0f, 13.8f)
            lineTo(5.5f, 12.8f)
        }
        // Tripod legs & mount
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12.0f, 13.0f)
            lineTo(12.0f, 21.0f)
            moveTo(12.0f, 14.5f)
            lineTo(7.5f, 21.0f)
            moveTo(12.0f, 14.5f)
            lineTo(16.5f, 21.0f)
        }
    }.build()
}

enum class BottomNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val iconColor: Color,
    val navRoute: String = route,
) {
    HOME("home", "Home", Icons.Filled.Home, Icons.Outlined.Home, Color(0xFF38BDF8)),
    LIBRARY(
        route = "library",
        label = "Library",
        selectedIcon = Icons.AutoMirrored.Filled.LibraryBooks,
        unselectedIcon = Icons.AutoMirrored.Outlined.LibraryBooks,
        iconColor = Color(0xFF818CF8),
        navRoute = "library?format=ALL",
    ),
    NEWS("newspapers", "News", Icons.Filled.Article, Icons.Outlined.Article, Color(0xFF2DD4BF)),
    FIND_BOOKS("find_books", "Find books", Icons.Filled.Search, Icons.Outlined.Search, Color(0xFFFBBF24)),
    SCIENCE("scientific_articles", "Science", TelescopeIcon, TelescopeIcon, Color(0xFF34D399)),
    ART("art", "Art", Icons.Filled.Image, Icons.Outlined.Image, Color(0xFFF472B6)),
    AI("general_ai", "AI", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, Color(0xFFA78BFA)),
    RADIO("radio", "Radio", Icons.Filled.Radio, Icons.Outlined.Radio, Color(0xFFFB923C)),
    AUDIOBOOKS("audiobooks", "Audiobooks", Icons.Filled.Headphones, Icons.Outlined.Headphones, Color(0xFF60A5FA)),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, Color(0xFF94A3B8)),
}

/** Active media state shown in the 1.5x Dynamic Island; null hides the island completely. */
data class DynamicIslandMedia(
    val isRadio: Boolean,
    val title: String,
    val subtitle: String,
    val isBuffering: Boolean,
    val onOpenScreen: () -> Unit,
    val onPause: () -> Unit,
)

/** Matches a destination against a tab route, including parameterised routes. */
private fun NavDestination.belongsToTab(route: String): Boolean = hierarchy.any { destination ->
    val current = destination.route ?: return@any false
    current == route ||
        current.substringBefore('?') == route ||
        current.startsWith("$route/")
}

@Composable
fun CitigenAdaptiveScaffold(
    navController: NavHostController,
    tabs: List<BottomNavTab> = BottomNavTab.entries,
    dynamicIsland: DynamicIslandMedia? = null,
    appTheme: AppThemePreset? = null,
    appThemeRoutes: Set<String> = emptySet(),
    content: @Composable () -> Unit,
) {
    val metrics = LocalAdaptiveMetrics.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    var navHidden by rememberSaveable { mutableStateOf(false) }

    val currentRoute = currentDestination?.route
    val appThemeActive = appTheme != null && currentRoute != null &&
        appThemeRoutes.any { route ->
            currentRoute == route ||
                currentRoute.substringBefore('?') == route ||
                currentRoute.startsWith("$route/")
        }

    val selectedIndex = tabs.indexOfFirst { tab ->
        currentDestination?.belongsToTab(tab.route) == true
    }
    val canShowNavigation = true
    val showNavigation = canShowNavigation && !navHidden

    fun navigateToTab(tab: BottomNavTab) {
        navController.navigate(tab.navRoute) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showNavigation) {
                ScrollablePhoneBottomDock(
                    tabs = tabs,
                    selectedIndex = selectedIndex,
                    metrics = metrics,
                    onSelect = ::navigateToTab,
                    onHideNav = { navHidden = true },
                )
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End)),
            ) {
                CitigenDynamicIslandBanner(
                    dynamicIsland = dynamicIsland,
                    metrics = metrics,
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            if (appThemeActive) {
                                Modifier
                            } else {
                                Modifier
                            },
                        )
                        .then(
                            if (dynamicIsland != null) {
                                Modifier.consumeWindowInsets(WindowInsets.statusBars)
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    if (appThemeActive && appTheme != null) {
                        AuroraBackdrop(appTheme = appTheme, modifier = Modifier.matchParentSize())
                        MaterialTheme(
                            colorScheme = MaterialTheme.colorScheme.copy(
                                primary = appTheme.accent,
                                secondary = appTheme.secondary,
                                onBackground = Color.White,
                                onSurface = Color.White,
                                onSurfaceVariant = Color(0xFFE2E8F0),
                                onPrimaryContainer = Color.White,
                                surface = appTheme.cardSurface.copy(alpha = 0.48f),
                                surfaceVariant = appTheme.cardSurface.copy(alpha = 0.38f),
                                background = appTheme.backgroundTop,
                            ),
                        ) {
                            CompositionLocalProvider(
                                LocalContentColor provides Color.White,
                                LocalAppTheme provides appTheme,
                            ) {
                                content()
                            }
                        }
                    } else {
                        content()
                    }

                    // Always-visible top-left restore pill when navigation is hidden
                    if (canShowNavigation && navHidden) {
                        Surface(
                            onClick = { navHidden = false },
                            shape = RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
                            color = Color(0xE60D1422),
                            border = BorderStroke(1.dp, ModernTokens.AccentBlue.copy(alpha = 0.75f)),
                            shadowElevation = 12.dp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .windowInsetsPadding(WindowInsets.statusBars)
                                .padding(top = 8.dp)
                                .zIndex(50f),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = "Show navigation",
                                    tint = ModernTokens.AccentBlue,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CitigenDynamicIslandBanner(
    dynamicIsland: DynamicIslandMedia?,
    metrics: AdaptiveMetrics,
) {
    var lastMedia by remember { mutableStateOf(dynamicIsland) }
    if (dynamicIsland != null) lastMedia = dynamicIsland

    AnimatedVisibility(
        visible = dynamicIsland != null,
        enter = expandVertically(tween(220)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(200)) + fadeOut(tween(150)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 6.dp, bottom = 6.dp, start = 12.dp, end = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            lastMedia?.let { media ->
                CitigenDynamicIslandPill(
                    media = media,
                    metrics = metrics,
                )
            }
        }
    }
}

/**
 * 1.5x stretched glassmorphic Dynamic Island capsule for live Radio & Audiobook playback.
 */
@Composable
private fun CitigenDynamicIslandPill(
    media: DynamicIslandMedia,
    metrics: AdaptiveMetrics,
) {
    val accent = if (media.isRadio) Color(0xFF38BDF8) else Color(0xFFA78BFA)
    val pulseTransition = rememberInfiniteTransition(label = "dynamicIslandPulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )

    val pillWidth = when (metrics.widthClass) {
        AdaptiveWidthClass.ULTRA_COMPACT -> (metrics.widthDp * 0.90f).coerceIn(250f, 320f).dp
        AdaptiveWidthClass.COMPACT -> (metrics.widthDp * 0.86f).coerceIn(290f, 390f).dp
        else -> (metrics.widthDp * 0.48f).coerceIn(360f, 480f).dp
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = Color(0xCC090F1A),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        shadowElevation = 12.dp,
        modifier = Modifier
            .width(pillWidth)
            .clickable(onClick = media.onOpenScreen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (media.isRadio) Icons.Filled.Radio else Icons.Filled.Headphones,
                    contentDescription = if (media.isRadio) "Radio" else "Audiobook",
                    tint = accent,
                    modifier = Modifier.size(16.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = pulseAlpha)),
                    )
                    Text(
                        text = media.title.ifBlank { if (media.isRadio) "Radio" else "Audiobook" },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = media.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                onClick = media.onPause,
                shape = CircleShape,
                color = accent.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Pause,
                        contentDescription = "Pause",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * Horizontally scrollable glassmorphic pill dock for 10 tabs + Hide toggle on phones,
 * with glowing left/right overflow chevrons.
 */
@Composable
internal fun ScrollablePhoneBottomDock(
    tabs: List<BottomNavTab>,
    selectedIndex: Int,
    metrics: AdaptiveMetrics,
    onSelect: (BottomNavTab) -> Unit,
    onHideNav: () -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val canScrollLeft by remember { derivedStateOf { listState.canScrollBackward } }
    val canScrollRight by remember { derivedStateOf { listState.canScrollForward } }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex in tabs.indices) {
            listState.animateScrollToItem(index = (selectedIndex - 1).coerceAtLeast(0))
        }
    }

    val minPillWidth = if (metrics.widthClass == AdaptiveWidthClass.ULTRA_COMPACT) 62.dp else 72.dp

    Surface(
        color = SciFiPanelStrong,
        tonalElevation = 8.dp,
        border = BorderStroke(1.dp, ModernTokens.SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = metrics.r(6f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canScrollLeft) {
                IconButton(
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem(
                                (listState.firstVisibleItemIndex - 2).coerceAtLeast(0),
                            )
                        }
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ChevronLeft,
                        contentDescription = "Scroll tabs left",
                        tint = ModernTokens.AccentBlue,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = metrics.r(6f), vertical = metrics.r(2f)),
                horizontalArrangement = Arrangement.spacedBy(metrics.r(6f)),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(items = tabs, key = { _, tab -> tab.route }) { index, tab ->
                    val selected = index == selectedIndex
                    Surface(
                        onClick = { if (!selected) onSelect(tab) },
                        shape = RoundedCornerShape(metrics.r(14f)),
                        color = if (selected) tab.iconColor.copy(alpha = 0.20f) else Color.Transparent,
                        border = if (selected) {
                            BorderStroke(1.dp, tab.iconColor.copy(alpha = 0.65f))
                        } else {
                            null
                        },
                        modifier = Modifier.widthIn(min = minPillWidth),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = metrics.r(10f), vertical = metrics.r(6f)),
                        ) {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                                tint = if (selected) tab.iconColor else tab.iconColor.copy(alpha = 0.72f),
                                modifier = Modifier.size(metrics.r(20f)),
                            )
                            Spacer(Modifier.height(metrics.r(3f)))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = metrics.sp(10f),
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (selected) ModernTokens.AccentBlue else ModernTokens.TextSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                item(key = "hide_nav_button") {
                    Surface(
                        onClick = onHideNav,
                        shape = RoundedCornerShape(metrics.r(14f)),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, ModernTokens.SubtleBorder),
                        modifier = Modifier.widthIn(min = minPillWidth),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = metrics.r(10f), vertical = metrics.r(6f)),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VisibilityOff,
                                contentDescription = "Hide navigation",
                                tint = ModernTokens.TextSecondary,
                                modifier = Modifier.size(metrics.r(20f)),
                            )
                            Spacer(Modifier.height(metrics.r(3f)))
                            Text(
                                text = "Hide",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = metrics.sp(10f),
                                ),
                                color = ModernTokens.TextSecondary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            if (canScrollRight) {
                IconButton(
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem(
                                (listState.firstVisibleItemIndex + 2).coerceAtMost(tabs.size),
                            )
                        }
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = "Scroll tabs right",
                        tint = ModernTokens.AccentBlue,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}
