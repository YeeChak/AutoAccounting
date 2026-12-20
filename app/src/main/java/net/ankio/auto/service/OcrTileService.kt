/*
 * Copyright (C) 2025 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package net.ankio.auto.service

import android.app.ActivityOptions
import android.app.PendingIntent
import android.os.Build
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import net.ankio.auto.R
import net.ankio.auto.service.ocr.OcrTools
import net.ankio.auto.storage.Logger
import org.ezbook.server.intent.OCRIntent

/** OCR 快速设置磁贴：点击触发手动 OCR 识别 */
class OcrTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.ocr_tile_title)
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = OCRIntent().toIntent().apply {
            putExtra("manual", true)
            putExtra(OcrService.EXTRA_FROM_TILE, true)
            val now = SystemClock.uptimeMillis()
            putExtra(OcrService.EXTRA_TILE_TIME, now)
            if (!OcrTools.isServiceConnected()) {
                putExtra(OcrService.EXTRA_TILE_RECOVERY, OcrService.recoveryTicket.issue(now))
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this,
                        0,
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        options.toBundle()
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }.onFailure {
            Logger.e("Tile activity launch failed, trying CoreService", it)
            intent.removeExtra(OcrService.EXTRA_TILE_TIME)
            CoreService.start(this, intent)
        }
    }
}
