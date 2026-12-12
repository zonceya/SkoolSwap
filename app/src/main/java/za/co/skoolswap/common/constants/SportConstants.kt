package za.co.skoolswap.common.constants

import za.co.skoolswap.domain.model.GearItem
import za.co.skoolswap.domain.model.SportItem
import za.co.skoolswap.R

object SportConstants {

    // Each sport is defined ONCE. IDs are the server's sub_categories.id
    // (main_category_id = 2, Sport). Do not invent IDs here.
    private val RUGBY = SportItem(16, "Rugby", R.drawable.ic_rugby)
    private val SOCCER = SportItem(17, "Soccer", R.drawable.ic_soccer)
    private val CRICKET = SportItem(18, "Cricket", R.drawable.ic_cricket)
    private val HOCKEY = SportItem(19, "Hockey", R.drawable.ic_hockey)
    private val NETBALL = SportItem(20, "Netball", R.drawable.ic_netball)
    private val BASKETBALL = SportItem(21, "Basketball", R.drawable.ic_basketball)
    private val SWIMMING = SportItem(25, "Swimming", R.drawable.ic_swimming)
    private val TENNIS = SportItem(26, "Tennis", R.drawable.ic_tennis)

    // All available sports
    val ALL_SPORTS = listOf(
        RUGBY, BASKETBALL, CRICKET, NETBALL, SOCCER, SWIMMING, HOCKEY, TENNIS
    )

    // Featured Sports Set 1
    val FEATURED_SET_1 = listOf(RUGBY, BASKETBALL, CRICKET, NETBALL)

    // Featured Sports Set 2 (alternate)
    val FEATURED_SET_2 = listOf(SOCCER, SWIMMING, TENNIS, HOCKEY)

    // More Sports Set 1 (chips) - the sports NOT featured in set 1
    val MORE_SET_1 = listOf(SOCCER, SWIMMING, TENNIS, HOCKEY)

    // More Sports Set 2 (chips) - the sports NOT featured in set 2
    val MORE_SET_2 = listOf(RUGBY, BASKETBALL, CRICKET, NETBALL)

    // Gear items (not sub-categories; SportFragment sends SUB_CATEGORY_ID = -1 for these)
    val GEAR_ITEMS = listOf(
        GearItem(1, "Boots", "boots"),
        GearItem(2, "Jerseys", "jersey"),
        GearItem(3, "Balls", "ball"),
        GearItem(4, "Bats", "bat"),
        GearItem(5, "Equipment", "equipment")
    )
}