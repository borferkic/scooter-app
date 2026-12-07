package dev.boris.scooter

import android.app.Application
import dev.boris.scooter.data.ScooterRepository

class ScooterApp : Application() {
    lateinit var repository: ScooterRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = ScooterRepository(this)
    }
}
