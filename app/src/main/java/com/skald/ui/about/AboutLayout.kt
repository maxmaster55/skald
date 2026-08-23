/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.BuildConfig
import com.skald.R
import com.skald.core.data.LinkData
import com.skald.presentation.about.AboutEvent
import com.skald.ui.about.data.AboutData
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.settings.components.SettingsSectionHeader

@Composable
fun AboutLayout(
    paddingValues: PaddingValues,
    listState: LazyListState,
    navigateToBrowserPage: (AboutEvent.OnNavigateToBrowserPage) -> Unit,
    navigateToLicenses: (AboutEvent.OnNavigateToLicenses) -> Unit,
    navigateToCredits: (AboutEvent.OnNavigateToCredits) -> Unit
) {
    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState
    ) {
        item {
            Spacer(modifier = Modifier.height(16.dp))
        }

        item {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(id = R.drawable.app_icon),
                    contentDescription = stringResource(id = R.string.app_icon_content_desc),
                    modifier = Modifier
                        .padding(14.dp)
                        .size(120.dp),
                    tint = Color.Unspecified
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(36.dp))
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        // What the app does, in plain language.
        item {
            AboutItem(
                title = stringResource(id = R.string.about_app_summary_title),
                description = stringResource(id = R.string.about_app_summary_desc),
                isOnClickEnabled = false
            )
        }

        item {
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        // A map of where every major feature lives, mirroring the Settings
        // screen's order so the two lists never drift apart.
        item {
            SettingsSectionHeader(text = stringResource(id = R.string.about_feature_map_title))
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.general_settings),
                description = stringResource(id = R.string.about_feature_map_general_desc),
                isOnClickEnabled = false
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.mascot_settings),
                description = stringResource(id = R.string.about_feature_map_mascot_desc),
                isOnClickEnabled = false
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.appearance_settings),
                description = stringResource(id = R.string.about_feature_map_appearance_desc),
                isOnClickEnabled = false
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.reader_settings),
                description = stringResource(id = R.string.about_feature_map_reader_desc),
                isOnClickEnabled = false
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.ai_voice_settings),
                description = stringResource(id = R.string.about_feature_map_ai_voice_desc),
                isOnClickEnabled = false
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.library_settings),
                description = stringResource(id = R.string.about_feature_map_library_desc),
                isOnClickEnabled = false
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.browse_settings),
                description = stringResource(id = R.string.about_feature_map_browse_desc),
                isOnClickEnabled = false
            )
        }

        item {
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.app_version_option),
                description = "${stringResource(R.string.app_name)} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                isOnClickEnabled = false
            )
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.source_code_option),
                description = stringResource(id = R.string.source_code_option_desc)
            ) {
                navigateToBrowserPage(
                    AboutEvent.OnNavigateToBrowserPage(
                        page = AboutData.SOURCE_CODE_URL
                    )
                )
            }
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.report_bug_option),
                description = null
            ) {
                navigateToBrowserPage(
                    AboutEvent.OnNavigateToBrowserPage(
                        page = LinkData.ISSUES
                    )
                )
            }
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.contributors_option),
                description = null
            ) {
                navigateToBrowserPage(
                    AboutEvent.OnNavigateToBrowserPage(
                        page = LinkData.CONTRIBUTORS
                    )
                )
            }
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.licenses_option),
                description = null
            ) {
                navigateToLicenses(AboutEvent.OnNavigateToLicenses)
            }
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.credits_option),
                description = null
            ) {
                navigateToCredits(AboutEvent.OnNavigateToCredits)
            }
        }

        // Thank-you for the project the companion bot is ported from.
        item {
            AboutItem(
                title = stringResource(id = R.string.bloub_credit_option),
                description = stringResource(id = R.string.bloub_credit_desc)
            ) {
                navigateToBrowserPage(
                    AboutEvent.OnNavigateToBrowserPage(
                        page = AboutData.BLOUB_URL
                    )
                )
            }
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.help_translate_option),
                description = null
            ) {
                navigateToBrowserPage(
                    AboutEvent.OnNavigateToBrowserPage(
                        page = LinkData.TRANSLATION
                    )
                )
            }
        }

        item {
            AboutItem(
                title = stringResource(id = R.string.support_development_option),
                description = null
            ) {
                navigateToBrowserPage(
                    AboutEvent.OnNavigateToBrowserPage(
                        page = LinkData.SUPPORT
                    )
                )
            }
        }

        item {
            AboutBadges(
                navigateToBrowserPage = navigateToBrowserPage
            )
        }
    }
}
