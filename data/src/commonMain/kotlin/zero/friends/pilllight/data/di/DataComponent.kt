package zero.friends.pilllight.data.di

import me.tatarka.inject.annotations.Component
import me.tatarka.inject.annotations.Provides
import zero.friends.pilllight.data.EdgeBagScannerRepository
import zero.friends.pilllight.data.HybridDrugCatalogRepository
import zero.friends.pilllight.data.LocalDemoBagScannerRepository
import zero.friends.pilllight.data.RoomMedicationRepository
import zero.friends.pilllight.data.local.DrugCatalogLocalDataSource
import zero.friends.pilllight.data.local.RoomDrugCatalogLocalDataSource
import zero.friends.pilllight.data.remote.BagScannerRemoteDataSource
import zero.friends.pilllight.data.remote.DrugCatalogRemoteDataSource
import zero.friends.pilllight.data.remote.EdgeBagScannerRemoteDataSource
import zero.friends.pilllight.data.remote.EdgeDrugCatalogRemoteDataSource
import zero.friends.pilllight.data.remote.PillLightEdgeApi
import zero.friends.pilllight.data.source.PillLightDatabase
import zero.friends.pilllight.data.source.dao.DurRuleDao
import zero.friends.pilllight.data.source.dao.MedicationDao
import zero.friends.pilllight.data.source.getDatabaseBuilder
import zero.friends.pilllight.data.source.getRoomDatabase
import zero.friends.pilllight.domain.repository.BagScannerRepository
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository

@Component
abstract class DataComponent {
    val database: PillLightDatabase by lazy {
        getRoomDatabase(getDatabaseBuilder())
    }

    val edgeApi: PillLightEdgeApi by lazy {
        PillLightEdgeApi()
    }

    val drugCatalogLocalDataSource: DrugCatalogLocalDataSource by lazy {
        RoomDrugCatalogLocalDataSource(durRuleDao = database.durRuleDao())
    }

    val drugCatalogRemoteDataSource: DrugCatalogRemoteDataSource by lazy {
        EdgeDrugCatalogRemoteDataSource(edgeApi = edgeApi)
    }

    val bagScannerRemoteDataSource: BagScannerRemoteDataSource by lazy {
        EdgeBagScannerRemoteDataSource(edgeApi = edgeApi)
    }

    val drugCatalogRepository: DrugCatalogRepository by lazy {
        HybridDrugCatalogRepository(
            localDataSource = drugCatalogLocalDataSource,
            remoteDataSource = drugCatalogRemoteDataSource,
        )
    }

    val medicationRepository: MedicationRepository by lazy {
        RoomMedicationRepository(database.medicationDao())
    }

    val bagScannerRepository: BagScannerRepository by lazy {
        EdgeBagScannerRepository(
            remoteDataSource = bagScannerRemoteDataSource,
            catalogRepository = drugCatalogRepository,
            demoFallback = LocalDemoBagScannerRepository(drugCatalogRepository),
        )
    }

    @Provides
    fun provideMedicationDao(): MedicationDao = database.medicationDao()

    @Provides
    fun provideDurRuleDao(): DurRuleDao = database.durRuleDao()

    @Provides
    fun provideDrugCatalogLocalDataSource(): DrugCatalogLocalDataSource = drugCatalogLocalDataSource

    @Provides
    fun provideDrugCatalogRemoteDataSource(): DrugCatalogRemoteDataSource = drugCatalogRemoteDataSource

    @Provides
    fun provideBagScannerRemoteDataSource(): BagScannerRemoteDataSource = bagScannerRemoteDataSource

    @Provides
    fun provideDrugCatalogRepository(): DrugCatalogRepository = drugCatalogRepository

    @Provides
    fun provideMedicationRepository(): MedicationRepository = medicationRepository

    @Provides
    fun provideBagScannerRepository(): BagScannerRepository = bagScannerRepository
}

expect fun createDataComponent(): DataComponent
