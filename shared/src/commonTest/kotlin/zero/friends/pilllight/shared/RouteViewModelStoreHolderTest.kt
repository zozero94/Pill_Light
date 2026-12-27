package zero.friends.pilllight.shared

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class RouteViewModelStoreHolderTest {

    private class TrackedViewModel(val id: String) : ViewModel() {
        var cleared: Boolean = false
        override fun onCleared() {
            cleared = true
        }
    }

    private fun obtain(holder: RouteViewModelStoreHolder, key: String): TrackedViewModel {
        val owner = holder.ownerFor(key)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T =
                TrackedViewModel(key) as T
        }
        return ViewModelProvider.create(owner, factory)[TrackedViewModel::class]
    }

    @Test
    fun ownerForReusesStoreAndClearKeyOnlyClearsTarget() {
        val holder = RouteViewModelStoreHolder()
        val first = obtain(holder, "bag:1")
        val reused = obtain(holder, "bag:1")
        val other = obtain(holder, "bag:2")

        assertSame(first, reused)
        holder.clearKey("bag:1")

        assertEquals(true, first.cleared)
        assertEquals(false, other.cleared)
        assertNotSame(first, obtain(holder, "bag:1"))
    }

    @Test
    fun clearKeysWithPrefixPreservesKeepKeyAndClearsStaleEntries() {
        val holder = RouteViewModelStoreHolder()
        val cal1 = obtain(holder, "monthly_calendar:1")
        val cal2 = obtain(holder, "monthly_calendar:2")
        val search = obtain(holder, "quick_search:1")

        holder.clearKeysWithPrefix(prefix = "monthly_calendar:", keepKey = "monthly_calendar:2")

        assertEquals(true, cal1.cleared)
        assertEquals(false, cal2.cleared)
        assertEquals(false, search.cleared)
    }
}
