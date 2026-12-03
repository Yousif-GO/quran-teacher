package com.quran.labs.androidquran.view

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.viewpager.widget.ViewPager
import com.quran.labs.androidquran.kidsclassroom.KidsClassroomManager

class QuranViewPager : ViewPager {

  constructor(context: Context) : super(context)

  constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

  override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
    // Touch-safe recording: prevent accidental page swipes while a child holds the phone reciting
    if (KidsClassroomManager.isTouchSafeRecordingActive()) {
      return false
    }
    return try {
      super.onInterceptTouchEvent(ev)
    } catch (e: IllegalArgumentException) {
      false
    }
  }

  override fun onTouchEvent(ev: MotionEvent): Boolean {
    if (KidsClassroomManager.isTouchSafeRecordingActive()) {
      return false
    }
    return try {
      super.onTouchEvent(ev)
    } catch (e: IllegalArgumentException) {
      false
    }
  }
}
