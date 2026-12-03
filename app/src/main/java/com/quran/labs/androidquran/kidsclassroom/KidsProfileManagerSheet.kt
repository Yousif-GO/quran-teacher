package com.quran.labs.androidquran.kidsclassroom

import android.content.res.Resources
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.flashcards.MemoryFlashcardManager

/**
 * Multi-kid profile switcher & manager bottom sheet for families sharing one Android device.
 * Allows instant switching between siblings, adding new child profiles with avatar & color,
 * renaming/customizing profiles, and deleting extra profiles safely.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KidsProfileSwitcherSheet(
  profilesState: KidsProfilesState,
  isArabic: Boolean,
  isDark: Boolean,
  res: Resources,
  onSelectProfile: (String) -> Unit,
  onCreateProfile: (name: String, avatar: String, colorHex: Long) -> Unit,
  onUpdateProfile: (profileId: String, name: String, avatar: String, colorHex: Long) -> Unit,
  onDeleteProfile: (String) -> Unit,
  onDismiss: () -> Unit
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var editingProfile by remember { mutableStateOf<KidsProfile?>(null) }
  var showCreateDialog by remember { mutableStateOf(false) }
  var pendingDeleteProfile by remember { mutableStateOf<KidsProfile?>(null) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    scrimColor = Color.Black.copy(alpha = 0.42f)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 600.dp)
        .verticalScroll(rememberScrollState())
        .navigationBarsPadding()
        .padding(horizontal = 20.dp, vertical = 10.dp)
        .testTag("kids_profiles_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "👨‍👩‍👧‍👦 ${res.getString(R.string.kids_profiles_title)}",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.ExtraBold
        )
        Text(
          text = res.getString(R.string.kids_profiles_subtitle),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }

      profilesState.profiles.forEach { profile ->
        val isActive = profile.id == profilesState.activeProfileId
        val (stars, badges) = remember(profile.id, profilesState) {
          KidsProfileStore.readProfileStats(context, profile.id)
        }
        val starsStr = MemoryFlashcardManager.formatNumber(stars, isArabic)
        val badgesStr = MemoryFlashcardManager.formatNumber(badges, isArabic)
        val displayName = profile.name.ifBlank {
          res.getString(R.string.kids_achievements_default_name)
        }
        val accentColor = Color(profile.accentColorHex)

        Surface(
          onClick = {
            onSelectProfile(profile.id)
            onDismiss()
          },
          shape = RoundedCornerShape(20.dp),
          color = when {
            isActive && isDark -> accentColor.copy(alpha = 0.24f)
            isActive -> accentColor.copy(alpha = 0.11f)
            isDark -> Color(0xFF102A3A)
            else -> Color(0xFFF8FAFC)
          },
          border = BorderStroke(
            width = if (isActive) 2.dp else 1.dp,
            color = if (isActive) accentColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("kids_profile_row_${profile.id}")
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Box(
              contentAlignment = Alignment.Center,
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.20f))
                .border(2.dp, accentColor, CircleShape)
            ) {
              Text(text = profile.avatarEmoji, fontSize = 24.sp)
            }

            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Text(
                  text = displayName,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false)
                )
                if (isActive) {
                  Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor
                  ) {
                    Text(
                      text = "✓ ${res.getString(R.string.kids_profiles_active_badge)}",
                      color = Color.White,
                      fontSize = 10.sp,
                      fontWeight = FontWeight.ExtraBold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                  }
                }
              }
              Text(
                text = res.getString(R.string.kids_profiles_stats_format, starsStr, badgesStr),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }

            Surface(
              onClick = { editingProfile = profile },
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
              modifier = Modifier
                .size(40.dp)
                .testTag("kids_profile_edit_${profile.id}")
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(text = "✏️", fontSize = 15.sp)
              }
            }

            if (profilesState.profiles.size > 1) {
              Surface(
                onClick = { pendingDeleteProfile = profile },
                shape = CircleShape,
                color = Color(0xFFEF4444).copy(alpha = 0.12f),
                modifier = Modifier
                  .size(40.dp)
                  .testTag("kids_profile_delete_${profile.id}")
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(text = "🗑️", fontSize = 15.sp)
                }
              }
            }
          }
        }
      }

      Button(
        onClick = { showCreateDialog = true },
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = Color(0xFF0F766E),
          contentColor = Color.White
        ),
        modifier = Modifier
          .fillMaxWidth()
          .defaultMinSize(minHeight = 52.dp)
          .testTag("kids_profile_add_btn")
      ) {
        Text(
          text = "＋ ${res.getString(R.string.kids_profiles_add_btn)}",
          fontWeight = FontWeight.ExtraBold,
          fontSize = 15.sp
        )
      }

      Spacer(modifier = Modifier.height(8.dp))
    }
  }

  if (showCreateDialog) {
    KidProfileEditorDialog(
      title = res.getString(R.string.kids_profiles_new_title),
      initialName = "",
      initialAvatar = KidsProfileStore.AVATAR_CHOICES[profilesState.profiles.size % KidsProfileStore.AVATAR_CHOICES.size],
      initialColorHex = KidsProfileStore.ACCENT_COLOR_CHOICES[profilesState.profiles.size % KidsProfileStore.ACCENT_COLOR_CHOICES.size],
      res = res,
      onDismiss = { showCreateDialog = false },
      onSave = { name, avatar, colorHex ->
        onCreateProfile(name, avatar, colorHex)
        showCreateDialog = false
        onDismiss()
      }
    )
  }

  val targetEdit = editingProfile
  if (targetEdit != null) {
    KidProfileEditorDialog(
      title = res.getString(R.string.kids_profiles_edit_title),
      initialName = targetEdit.name,
      initialAvatar = targetEdit.avatarEmoji,
      initialColorHex = targetEdit.accentColorHex,
      res = res,
      onDismiss = { editingProfile = null },
      onSave = { name, avatar, colorHex ->
        onUpdateProfile(targetEdit.id, name, avatar, colorHex)
        editingProfile = null
      }
    )
  }

  val targetDelete = pendingDeleteProfile
  if (targetDelete != null) {
    val deleteDisplayName = targetDelete.name.ifBlank {
      res.getString(R.string.kids_achievements_default_name)
    }
    AlertDialog(
      onDismissRequest = { pendingDeleteProfile = null },
      title = {
        Text(
          text = res.getString(R.string.kids_profiles_delete_confirm_title, deleteDisplayName),
          fontWeight = FontWeight.ExtraBold
        )
      },
      text = {
        Text(text = res.getString(R.string.kids_profiles_delete_confirm_body))
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteProfile(targetDelete.id)
            pendingDeleteProfile = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
        ) {
          Text(res.getString(R.string.kids_profiles_delete_btn))
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteProfile = null }) {
          Text(res.getString(R.string.kids_achievements_cancel_btn))
        }
      }
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KidProfileEditorDialog(
  title: String,
  initialName: String,
  initialAvatar: String,
  initialColorHex: Long,
  res: Resources,
  onDismiss: () -> Unit,
  onSave: (name: String, avatar: String, colorHex: Long) -> Unit
) {
  var draftName by remember(initialName) { mutableStateOf(initialName) }
  var selectedAvatar by remember(initialAvatar) { mutableStateOf(initialAvatar) }
  var selectedColor by remember(initialColorHex) { mutableLongStateOf(initialColorHex) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(text = title, fontWeight = FontWeight.ExtraBold)
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        OutlinedTextField(
          value = draftName,
          onValueChange = { if (it.length <= 28) draftName = it },
          singleLine = true,
          label = { Text(res.getString(R.string.kids_profiles_name_label)) },
          placeholder = { Text(res.getString(R.string.kids_achievements_edit_name_hint)) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("kid_profile_name_input")
        )

        Text(
          text = res.getString(R.string.kids_profiles_avatar_label),
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          KidsProfileStore.AVATAR_CHOICES.forEach { emoji ->
            val selected = emoji == selectedAvatar
            val accent = Color(selectedColor)
            Box(
              contentAlignment = Alignment.Center,
              modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (selected) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .border(
                  width = if (selected) 2.dp else 1.dp,
                  color = if (selected) accent else Color.Transparent,
                  shape = CircleShape
                )
                .clickable { selectedAvatar = emoji }
            ) {
              Text(text = emoji, fontSize = 22.sp)
            }
          }
        }

        Text(
          text = res.getString(R.string.kids_profiles_color_label),
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          KidsProfileStore.ACCENT_COLOR_CHOICES.forEach { colorHex ->
            val selected = colorHex == selectedColor
            Box(
              contentAlignment = Alignment.Center,
              modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color(colorHex))
                .border(
                  width = if (selected) 3.dp else 0.dp,
                  color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                  shape = CircleShape
                )
                .clickable { selectedColor = colorHex }
            ) {
              if (selected) {
                Text(text = "✓", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(draftName, selectedAvatar, selectedColor) },
        modifier = Modifier
          .defaultMinSize(minHeight = 48.dp)
          .testTag("kid_profile_save_btn")
      ) {
        Text(res.getString(R.string.kids_achievements_save_btn))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
      ) {
        Text(res.getString(R.string.kids_achievements_cancel_btn))
      }
    }
  )
}
