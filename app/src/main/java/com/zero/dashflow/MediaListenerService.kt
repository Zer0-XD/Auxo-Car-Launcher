package com.zero.dashflow

import android.service.notification.NotificationListenerService

/**
 * Empty on purpose. Android only exposes other apps' media sessions to an enabled
 * notification listener; no notifications are read.
 */
class MediaListenerService : NotificationListenerService()
