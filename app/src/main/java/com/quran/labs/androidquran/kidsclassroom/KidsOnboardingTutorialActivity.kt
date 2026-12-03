package com.quran.labs.androidquran.kidsclassroom

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.common.ui.core.QuranTheme
import com.quran.labs.androidquran.flashcards.MemoryFlashcardManager
import com.quran.labs.androidquran.memorization.MemorizationFormatting
import com.quran.labs.androidquran.ui.QuranActivity
import com.quran.labs.androidquran.util.QuranSettings
import kotlinx.coroutines.launch

/**
 * First-launch interactive walkthrough shown automatically when a user first installs and opens
 * the app (and replayable anytime from Kids Mode -> My Space).
 *
 * Introduces:
 * 1. Full-Page Color-Coded Tajweed Mushaf & 100% Offline Private AI Teacher
 * 2. Listen & Repeat with the active Ayah clearly visible & highlighted on the page
 * 3. Touch-Safe Recording & the dedicated "Send Now" button
 * 4. Multi-Kid Family Profiles (with optional quick name + avatar setup right inside step 4)
 */
class KidsOnboardingTutorialActivity : AppCompatActivity() {

  private var destinationIntent: Intent? = null
  private var isReplayMode: Boolean = false

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)

    KidsProfileStore.initialize(applicationContext)
    destinationIntent = IntentCompat.getParcelableExtra(intent, EXTRA_DESTINATION, Intent::class.java)
    isReplayMode = intent.getBooleanExtra(EXTRA_IS_REPLAY, false)
    val isNightMode = QuranSettings.getInstance(this).isNightMode

    setContent {
      QuranTheme(useDarkTheme = isNightMode) {
        KidsOnboardingTutorialScreen(
          isDark = isNightMode,
          isReplay = isReplayMode,
          onComplete = { openKidsMode, childName, avatarEmoji ->
            completeTutorial(openKidsMode, childName, avatarEmoji)
          }
        )
      }
    }

    onBackPressedDispatcher.addCallback(this) {
      completeTutorial(openKidsMode = false, childName = "", avatarEmoji = null)
    }
  }

  private fun completeTutorial(
    openKidsMode: Boolean,
    childName: String,
    avatarEmoji: String?
  ) {
    if (isFinishing) return
    val trimmed = childName.trim()
    val active = KidsProfileStore.state.value.activeProfile
    if (trimmed.isNotBlank() || (avatarEmoji != null && avatarEmoji != active.avatarEmoji)) {
      KidsProfileStore.updateProfile(
        context = this,
        profileId = active.id,
        name = trimmed.ifBlank { active.name },
        avatarEmoji = avatarEmoji ?: active.avatarEmoji,
        accentColorHex = active.accentColorHex
      )
    }
    markCompleted(this)

    if (isReplayMode) {
      finish()
      return
    }

    val nextIntent = if (openKidsMode) {
      KidsModeActivity.createIntent(this, KidsModeTab.ISLANDS).apply {
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
      }
    } else {
      destinationIntent ?: Intent(this, QuranActivity::class.java)
    }
    startActivity(nextIntent)
    finish()
  }

  companion object {
    private const val PREFS_NAME = "tilawi_onboarding_prefs"
    private const val KEY_COMPLETED_V1 = "onboarding_tutorial_completed_v1"
    private const val EXTRA_DESTINATION = "onboarding_destination_intent"
    private const val EXTRA_IS_REPLAY = "onboarding_is_replay"

    fun shouldShow(context: Context): Boolean {
      return !context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_COMPLETED_V1, false)
    }

    fun markCompleted(context: Context) {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_COMPLETED_V1, true)
        .apply()
    }

    internal fun resetForTests(context: Context) {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .remove(KEY_COMPLETED_V1)
        .commit()
    }

    fun createIntent(
      context: Context,
      destination: Intent? = null,
      isReplay: Boolean = false
    ): Intent = Intent(context, KidsOnboardingTutorialActivity::class.java).apply {
      if (destination != null) {
        putExtra(EXTRA_DESTINATION, destination)
      }
      putExtra(EXTRA_IS_REPLAY, isReplay)
    }
  }
}

private data class TutorialSlide(
  val emoji: String,
  val badgeText: String,
  val accentColor: Color,
  val titleRes: Int,
  val bodyRes: Int
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KidsOnboardingTutorialScreen(
  isDark: Boolean,
  isReplay: Boolean,
  onComplete: (openKidsMode: Boolean, childName: String, avatarEmoji: String?) -> Unit
) {
  val context = LocalContext.current
  val config = LocalConfiguration.current
  val isArabic = remember(context, config) { MemoryFlashcardManager.isAppInArabicMode(context) }
  val res = remember(context, isArabic) { MemorizationFormatting.localizedResources(context, isArabic) }
  val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
  val coroutineScope = rememberCoroutineScope()

  val slides = remember(isArabic) {
    listOf(
      TutorialSlide(
        emoji = "📖",
        badgeText = if (isArabic) "١ / ٤" else "1 / 4",
        accentColor = Color(0xFF0F766E),
        titleRes = R.string.tutorial_step1_title,
        bodyRes = R.string.tutorial_step1_body
      ),
      TutorialSlide(
        emoji = "🎧",
        badgeText = if (isArabic) "٢ / ٤" else "2 / 4",
        accentColor = Color(0xFF0284C7),
        titleRes = R.string.tutorial_step2_title,
        bodyRes = R.string.tutorial_step2_body
      ),
      TutorialSlide(
        emoji = "🛡️",
        badgeText = if (isArabic) "٣ / ٤" else "3 / 4",
        accentColor = Color(0xFF059669),
        titleRes = R.string.tutorial_step3_title,
        bodyRes = R.string.tutorial_step3_body
      ),
      TutorialSlide(
        emoji = "👨‍👩‍👧‍👦",
        badgeText = if (isArabic) "٤ / ٤" else "4 / 4",
        accentColor = Color(0xFFD97706),
        titleRes = R.string.tutorial_step4_title,
        bodyRes = R.string.tutorial_step4_body
      )
    )
  }

  val pagerState = rememberPagerState(pageCount = { slides.size })
  val activeProfile = remember { KidsProfileStore.state.value.activeProfile }
  var childNameDraft by remember { mutableStateOf(activeProfile.name) }
  var selectedAvatar by remember { mutableStateOf(activeProfile.avatarEmoji) }

  CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            if (isDark) listOf(Color(0xFF061624), Color(0xFF0B2538))
            else listOf(Color(0xFFECFEFF), Color(0xFFF0FDF4), Color(0xFFFFFBEB))
          )
        )
        .statusBarsPadding()
        .navigationBarsPadding()
        .testTag("kids_onboarding_tutorial_screen"),
      contentAlignment = Alignment.Center
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .widthIn(max = 600.dp)
          .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        // Top Skip Row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = slides[pagerState.currentPage].accentColor.copy(alpha = 0.14f)
          ) {
            Text(
              text = slides[pagerState.currentPage].badgeText,
              color = slides[pagerState.currentPage].accentColor,
              fontSize = 12.sp,
              fontWeight = FontWeight.ExtraBold,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
          }

          TextButton(
            onClick = { onComplete(false, childNameDraft, selectedAvatar) },
            modifier = Modifier.testTag("tutorial_skip_btn")
          ) {
            Text(
              text = res.getString(R.string.tutorial_skip_btn),
              fontWeight = FontWeight.Bold
            )
          }
        }

        // Swipeable Tutorial Slides
        HorizontalPager(
          state = pagerState,
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
        ) { pageIdx ->
          val slide = slides[pageIdx]
          Column(
            modifier = Modifier
              .fillMaxSize()
              .verticalScroll(rememberScrollState())
              .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
          ) {
            Surface(
              shape = CircleShape,
              color = slide.accentColor.copy(alpha = 0.16f),
              border = BorderStroke(2.dp, slide.accentColor.copy(alpha = 0.45f)),
              modifier = Modifier.size(112.dp)
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(text = slide.emoji, fontSize = 52.sp)
              }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
              text = res.getString(slide.titleRes),
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.ExtraBold,
              textAlign = TextAlign.Center,
              color = if (isDark) Color.White else Color(0xFF0F172A)
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
              text = res.getString(slide.bodyRes),
              style = MaterialTheme.typography.bodyLarge,
              textAlign = TextAlign.Center,
              color = if (isDark) Color(0xFFCBD5E1) else Color(0xFF334155),
              lineHeight = 24.sp,
              modifier = Modifier.padding(horizontal = 8.dp)
            )

            // Visual preview pill on Step 3 showing the exact "Send Now" button
            if (pageIdx == 2) {
              Spacer(modifier = Modifier.height(20.dp))
              Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF059669),
                shadowElevation = 4.dp
              ) {
                Text(
                  text = "➤  ${res.getString(R.string.kids_send_now_btn)}",
                  color = Color.White,
                  fontSize = 15.sp,
                  fontWeight = FontWeight.ExtraBold,
                  modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
              }
            }

            // Optional Quick Profile Setup right inside Step 4
            if (pageIdx == 3) {
              Spacer(modifier = Modifier.height(18.dp))
              Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (isDark) Color(0xFF0F2D3D) else Color.White,
                border = BorderStroke(1.dp, Color(0xFF0D9488).copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
              ) {
                Column(
                  modifier = Modifier.padding(14.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                  horizontalAlignment = Alignment.CenterHorizontally
                ) {
                  OutlinedTextField(
                    value = childNameDraft,
                    onValueChange = { if (it.length <= 28) childNameDraft = it },
                    singleLine = true,
                    placeholder = { Text(res.getString(R.string.tutorial_step4_name_hint)) },
                    modifier = Modifier
                      .fillMaxWidth()
                      .testTag("tutorial_child_name_input")
                  )
                  FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                  ) {
                    KidsProfileStore.AVATAR_CHOICES.take(6).forEach { emoji ->
                      val chosen = emoji == selectedAvatar
                      Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                          .size(42.dp)
                          .clip(CircleShape)
                          .background(
                            if (chosen) Color(0xFF0F766E).copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                          )
                          .border(
                            width = if (chosen) 2.dp else 0.dp,
                            color = if (chosen) Color(0xFF0F766E) else Color.Transparent,
                            shape = CircleShape
                          )
                          .clickable { selectedAvatar = emoji }
                      ) {
                        Text(text = emoji, fontSize = 21.sp)
                      }
                    }
                  }
                }
              }
            }
          }
        }

        // Page indicator dots
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.padding(vertical = 12.dp)
        ) {
          slides.indices.forEach { idx ->
            val selected = idx == pagerState.currentPage
            Box(
              modifier = Modifier
                .size(width = if (selected) 26.dp else 8.dp, height = 8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(
                  if (selected) slides[pagerState.currentPage].accentColor
                  else Color(0xFF94A3B8).copy(alpha = 0.45f)
                )
            )
          }
        }

        // Bottom Navigation Actions
        val isLastPage = pagerState.currentPage == slides.lastIndex
        if (!isLastPage) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            if (pagerState.currentPage > 0) {
              OutlinedButton(
                onClick = {
                  coroutineScope.launch {
                    pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                  }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                  .weight(0.75f)
                  .defaultMinSize(minHeight = 52.dp)
              ) {
                Text(
                  text = res.getString(R.string.tutorial_back_btn),
                  fontWeight = FontWeight.Bold
                )
              }
            }

            Button(
              onClick = {
                coroutineScope.launch {
                  pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(slides.lastIndex))
                }
              },
              shape = RoundedCornerShape(16.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = slides[pagerState.currentPage].accentColor,
                contentColor = Color.White
              ),
              modifier = Modifier
                .weight(1.25f)
                .defaultMinSize(minHeight = 52.dp)
                .testTag("tutorial_next_btn")
            ) {
              Text(
                text = res.getString(R.string.tutorial_next_btn),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
            }
          }
        } else {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Button(
              onClick = { onComplete(true, childNameDraft, selectedAvatar) },
              shape = RoundedCornerShape(16.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF0F766E),
                contentColor = Color.White
              ),
              modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .testTag("tutorial_start_kids_btn")
            ) {
              Text(
                text = if (isReplay) {
                  "✓ ${res.getString(R.string.tutorial_done_btn)}"
                } else {
                  "🏝️ ${res.getString(R.string.tutorial_start_kids_btn)}"
                },
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
            }

            if (!isReplay) {
              OutlinedButton(
                onClick = { onComplete(false, childNameDraft, selectedAvatar) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .defaultMinSize(minHeight = 48.dp)
                  .testTag("tutorial_open_quran_btn")
              ) {
                Text(
                  text = "📖 ${res.getString(R.string.tutorial_open_quran_btn)}",
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }
        }
      }
    }
  }
}
