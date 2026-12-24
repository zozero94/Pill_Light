package zero.friends.pilllight.data.di

import me.tatarka.inject.annotations.Component
import me.tatarka.inject.annotations.Provides
import zero.friends.pilllight.data.EdgeBagScannerRepository
import zero.friends.pilllight.data.HybridDrugCatalogRepository
import zero.friends.pilllight.data.LocalDemoBagScannerRepository
import zero.friends.pilllight.data.RoomMedicationRepository
import zero.friends.pilllight.data.remote.PillLightEdgeApi
import zero.friends.pilllight.data.source.PillLightDatabase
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

    val drugCatalogRepository: DrugCatalogRepository by lazy {
        HybridDrugCatalogRepository(edgeApi = edgeApi)
    }

    val medicationRepository: MedicationRepository by lazy {
        RoomMedicationRepository(database.medicationDao())
    }

    val bagScannerRepository: BagScannerRepository by lazy {
        EdgeBagScannerRepository(
            edgeApi = edgeApi,
            catalogRepository = drugCatalogRepository,
            demoFallback = LocalDemoBagScannerRepository(drugCatalogRepository),
        )
    }

    @Provides
    fun provideMedicationDao(): MedicationDao = database.medicationDao()

    @Provides
    fun provideDrugCatalogRepository(): DrugCatalogRepository = drugCatalogRepository

    @Provides
    fun provideMedicationRepository(): MedicationRepository = medicationRepository

    @Provides
    fun provideBagScannerRepository(): BagScannerRepository = bagScannerRepository
}

expect fun createDataComponent(): DataComponent
