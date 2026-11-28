package com.quran.data.page.provider.tajweed

import com.quran.data.source.PageSizeCalculator

class TajweedPageSizeCalculator : PageSizeCalculator {
  override fun getWidthParameter(): String = "1280"

  override fun getTabletWidthParameter(): String = "1280"

  override fun setOverrideParameter(parameter: String) {
    // Tajweed Mushaf always uses width 1280 on quran.app/data/tajweed
  }
}
