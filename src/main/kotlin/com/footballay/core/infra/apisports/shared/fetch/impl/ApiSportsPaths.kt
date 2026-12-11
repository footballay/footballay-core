package com.footballay.core.infra.apisports.shared.fetch.impl

class ApiSportsPaths {
    companion object {
        /**
         * ex. ?id=1208397&timezone=Asia%2FSeoul
         *
         * timezone is optional, default is UTC
         */
        const val FIXTURE_SINGLE: String = "/fixtures"

        /**
         * ex. ?league=39&season=2024
         *
         * season is essential
         */
        const val FIXTURES_OF_LEAGUE: String = "/fixtures"

        /**
         * ex. ?current=true
         */
        const val LEAGUES_CURRENT: String = "/leagues"

        /**
         * ex. ?team=50
         */
        const val SQUAD_OF_TEAM: String = "/players/squads"

        /**
         * ex. ?league=39&season=2024
         *
         * season is essential
         */
        const val TEAMS_OF_LEAGUE: String = "/teams"

        /**
         * no additional query parameters
         */
        const val STATUS: String = "/status"
    }
}
