package com.example.nabdcoder.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRouteTest {
    @Test
    fun definesSixUniqueRoutes() {
        val routes = AppRoute.entries.map { it.path }

        assertEquals(6, routes.size)
        assertEquals(6, routes.toSet().size)
    }

    @Test
    fun startDestinationIsADeclaredRouteAndIsSessionHome() {
        assertTrue(AppRoute.entries.any { it.path == AppRoute.startDestination })
        assertEquals(AppRoute.Session.path, AppRoute.startDestination)
    }
}
