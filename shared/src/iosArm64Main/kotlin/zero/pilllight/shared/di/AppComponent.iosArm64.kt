package zero.pilllight.shared.di

import zero.pilllight.data.di.DataComponent

actual fun createAppComponent(dataComponent: DataComponent): AppComponent =
    AppComponent::class.create(dataComponent)
