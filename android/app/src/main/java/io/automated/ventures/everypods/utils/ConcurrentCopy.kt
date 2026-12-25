package io.automated.ventures.everypods.utils

/**
 * Copies a collection that another thread may change at the same moment.
 *
 * Kotlin's toList() and toSet() read the size first and, when it is 1, take that one element. If it is removed in
 * between, they throw. This copies in one step through toArray(), which the java.util.concurrent collections support
 * safely. Use it for those; a plain HashMap still needs a lock or a single thread.
 */
fun <T> Collection<T>.concurrentCopy(): List<T> = ArrayList(this)
