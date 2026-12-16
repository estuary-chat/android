package chat.estuary.platform

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** For work that blocks a thread (files, loading native code): Dispatchers.IO. */
val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
