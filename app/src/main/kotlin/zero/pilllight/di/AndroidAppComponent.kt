package zero.pilllight.di

import android.content.Context
import me.tatarka.inject.annotations.Component
import me.tatarka.inject.annotations.Provides
import zero.pilllight.data.di.DataComponent

@Component
abstract class AndroidAppComponent(
    val dataComponent: DataComponent,
    @get:Provides val applicationContext: Context,
)
