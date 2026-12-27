package com.example.noteapp.platform

import java.lang.management.ManagementFactory

actual fun memoryBytes(): Long =
    (ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean)?.totalMemorySize ?: 0L

actual fun onMainThread(block: () -> Unit) = java.awt.EventQueue.invokeLater(block)
