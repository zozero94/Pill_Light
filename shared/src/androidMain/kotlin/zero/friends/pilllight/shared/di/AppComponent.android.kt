package zero.friends.pilllight.shared.di

import zero.friends.pilllight.data.di.DataComponent

actual fun createAppComponent(dataComponent: DataComponent): AppComponent =
    AppComponent::class.create(dataComponent)
