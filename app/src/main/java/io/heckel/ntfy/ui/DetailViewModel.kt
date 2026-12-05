package io.heckel.ntfy.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import io.heckel.ntfy.db.Notification
import io.heckel.ntfy.db.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class DetailNotificationsState(
    val notifications: List<Notification>,
    val dateSnapshot: NotificationDateNavigator.Snapshot
)

class DetailViewModel(private val repository: Repository) : ViewModel() {
    private val searchQuery = MutableStateFlow("")
    private var cachedSubscriptionId: Long? = null
    private var cachedStateLiveData: LiveData<DetailNotificationsState>? = null

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun hasSearchQuery(): Boolean = searchQuery.value.isNotBlank()

    fun list(subscriptionId: Long): LiveData<List<Notification>> {
        return repository.getNotificationsLiveData(subscriptionId)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun listState(subscriptionId: Long): LiveData<DetailNotificationsState> {
        val existing = cachedStateLiveData
        if (existing != null && cachedSubscriptionId == subscriptionId) {
            return existing
        }
        val liveData = searchQuery.flatMapLatest { query ->
            if (query.isBlank()) {
                flow {
                    // Stage 1: Immediately load the first screenful using the indexed LIMIT query
                    // so the UI renders without waiting for thousands of older rows to deserialize.
                    val initialPage = repository.getRecentNotifications(subscriptionId, INITIAL_PAGE_SIZE)
                    val initialSnapshot = NotificationDateNavigator.buildSnapshot(initialPage)
                    emit(DetailNotificationsState(initialPage, initialSnapshot))

                    // Stage 2: Stream the full list in the background and pre-index dates off the main thread.
                    var firstFullEmission = true
                    repository.getNotificationsFlow(subscriptionId).collect { fullList ->
                        if (firstFullEmission) {
                            firstFullEmission = false
                            if (fullList.size == initialPage.size && fullList == initialPage) {
                                return@collect
                            }
                        }
                        val fullSnapshot = NotificationDateNavigator.buildSnapshot(fullList)
                        emit(DetailNotificationsState(fullList, fullSnapshot))
                    }
                }
            } else {
                repository.getNotificationsFilteredFlow(subscriptionId, query).map { filtered ->
                    DetailNotificationsState(
                        notifications = filtered,
                        dateSnapshot = NotificationDateNavigator.buildSnapshot(filtered)
                    )
                }
            }
        }
            .flowOn(Dispatchers.Default)
            .asLiveData(viewModelScope.coroutineContext, timeoutInMs = 0L)

        cachedSubscriptionId = subscriptionId
        cachedStateLiveData = liveData
        return liveData
    }

    fun markAsDeleted(notificationId: String) = viewModelScope.launch(Dispatchers.IO) {
        repository.markAsDeleted(notificationId)
    }

    companion object {
        private const val INITIAL_PAGE_SIZE = 50
    }
}

class DetailViewModelFactory(private val repository: Repository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        with(modelClass){
            when {
                isAssignableFrom(DetailViewModel::class.java) -> DetailViewModel(repository) as T
                else -> throw IllegalArgumentException("Unknown viewModel class $modelClass")
            }
        }
}
