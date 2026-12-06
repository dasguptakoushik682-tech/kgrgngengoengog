package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.SidebarActiveEnd
import com.example.ui.theme.SidebarActiveStart
import com.example.ui.theme.SidebarSurface
import com.example.ui.theme.SkyBlueBright
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

data class DashboardNavItem(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val isAction: Boolean = false
)

@Composable
fun VidyasagarBrandEmblem(
    instituteName: String = "VIDYASAGAR",
    subtitle: String = "INSTITUTE",
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(id = R.drawable.app_icon_art),
            contentDescription = "$instituteName Official Logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF04162E))
                .border(1.25.dp, SkyBluePrimary.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = instituteName.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = SkyBluePrimary,
                letterSpacing = 1.6.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
fun DashboardKpiCard(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = modifier
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
        .clip(RoundedCornerShape(16.dp))
        .then(
            if (onClick != null) {
                Modifier
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onClick)
            } else {
                Modifier
            }
        )
    Surface(
        modifier = cardModifier,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveDashboardShell(
    instituteName: String,
    pageTitle: String,
    roleTitle: String,
    roleSubtitle: String,
    navItems: List<DashboardNavItem>,
    selectedKey: String,
    bottomNavKeys: List<String>,
    onSelectItem: (DashboardNavItem) -> Unit,
    onSwitchRole: () -> Unit,
    logoutLabel: String = "Logout",
    roleIcon: ImageVector = Icons.Filled.Shield,
    topBarActions: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (isWideLaptop: Boolean, screenWidthDp: Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_hero_banner),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.14f,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ObsidianBlack.copy(alpha = 0.72f),
                            ObsidianBlack.copy(alpha = 0.90f),
                            ObsidianBlack.copy(alpha = 0.97f)
                        )
                    )
                )
        )
        val screenWidthDp = maxWidth.value.toInt()
        val isWideLaptop = maxWidth >= 840.dp

        if (isWideLaptop) {
            // Laptop / Desktop / Wide Tablet: Persistent Left Sidebar + Top Header + Content
            Scaffold(
                containerColor = Color.Transparent,
                floatingActionButton = floatingActionButton
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    SidebarColumn(
                        instituteName = instituteName,
                        roleTitle = roleTitle,
                        roleSubtitle = roleSubtitle,
                        roleIcon = roleIcon,
                        navItems = navItems,
                        selectedKey = selectedKey,
                        logoutLabel = logoutLabel,
                        onSelectItem = onSelectItem,
                        onSwitchRole = onSwitchRole,
                        modifier = Modifier
                            .width(248.dp)
                            .fillMaxHeight()
                    )

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(ObsidianBorder.copy(alpha = 0.7f))
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                    ) {
                        // Laptop Top Section Header Bar matching reference screenshot
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SidebarSurface)
                                .statusBarsPadding()
                                .heightIn(min = 64.dp)
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = pageTitle,
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                topBarActions()
                            }
                        }
                        HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.7f))

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            content(true, screenWidthDp)
                        }
                    }
                }
            }
        } else {
            // Mobile / Compact: Modal Navigation Drawer + TopAppBar + Quick Bottom NavigationBar
            val mobileBottomItems = navItems.filter { it.key in bottomNavKeys }

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = SidebarSurface,
                        modifier = Modifier.width(276.dp)
                    ) {
                        SidebarColumn(
                            instituteName = instituteName,
                            roleTitle = roleTitle,
                            roleSubtitle = roleSubtitle,
                            roleIcon = roleIcon,
                            navItems = navItems,
                            selectedKey = selectedKey,
                            logoutLabel = logoutLabel,
                            onSelectItem = { item ->
                                scope.launch { drawerState.close() }
                                onSelectItem(item)
                            },
                            onSwitchRole = {
                                scope.launch { drawerState.close() }
                                onSwitchRole()
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            ) {
                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("mobile_drawer_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Menu,
                                        contentDescription = "Open Navigation Menu",
                                        tint = TextPrimary
                                    )
                                }
                            },
                            title = {
                                Column {
                                    Text(
                                        text = pageTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$roleTitle • ${instituteName.uppercase()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SkyBlueBright,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            actions = { topBarActions() },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = SidebarSurface)
                        )
                    },
                    floatingActionButton = floatingActionButton,
                    bottomBar = {
                        NavigationBar(
                            containerColor = SidebarSurface,
                            modifier = Modifier.navigationBarsPadding()
                        ) {
                            mobileBottomItems.forEach { item ->
                                NavigationBarItem(
                                    selected = selectedKey == item.key,
                                    onClick = { onSelectItem(item) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    label = {
                                        Text(
                                            text = item.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = SkyBluePrimary,
                                        selectedTextColor = SkyBlueBright,
                                        indicatorColor = SkyBlueMuted,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    )
                                )
                            }
                        }
                    }
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        content(false, screenWidthDp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarColumn(
    instituteName: String,
    roleTitle: String,
    roleSubtitle: String,
    roleIcon: ImageVector,
    navItems: List<DashboardNavItem>,
    selectedKey: String,
    logoutLabel: String,
    onSelectItem: (DashboardNavItem) -> Unit,
    onSwitchRole: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(SidebarSurface)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Brand Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp)
        ) {
            VidyasagarBrandEmblem(
                instituteName = instituteName.substringBefore(" ").ifBlank { "VIDYASAGAR" },
                subtitle = "INSTITUTE"
            )
        }

        HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))

        // Navigation Items
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            navItems.forEach { item ->
                val isSelected = !item.isAction && selectedKey == item.key
                val itemModifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .then(
                        if (isSelected) {
                            Modifier.background(
                                Brush.horizontalGradient(
                                    listOf(SidebarActiveStart, SidebarActiveEnd)
                                )
                            )
                        } else {
                            Modifier.background(Color.Transparent)
                        }
                    )
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onSelectItem(item) }
                    .testTag("nav_item_${item.key}")
                    .padding(horizontal = 14.dp, vertical = 12.dp)

                Row(
                    modifier = itemModifier,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (isSelected) Color.White else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) Color.White else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))

        // Bottom Role Card + Logout Action
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(ObsidianCard),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = roleIcon,
                        contentDescription = roleTitle,
                        tint = SkyBluePrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = roleTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = roleSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onSwitchRole)
                    .testTag("sidebar_logout_button")
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = logoutLabel,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = logoutLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}
