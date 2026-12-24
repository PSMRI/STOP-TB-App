package org.piramalswasthya.stoptb.configuration
import android.content.res.Resources
import dagger.hilt.android.scopes.ActivityRetainedScoped
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.BenListAdapter
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
//import org.piramalswasthya.stoptb.helpers.isCounsellingOfficerRole
//import org.piramalswasthya.stoptb.helpers.isNurseRole
import org.piramalswasthya.stoptb.model.Icon
import org.piramalswasthya.stoptb.repositories.RecordsRepo
import org.piramalswasthya.stoptb.ui.home_activity.communicable_diseases.CdFragmentDirections
import org.piramalswasthya.stoptb.ui.home_activity.home.PendingListIconsFragmentDirections
import org.piramalswasthya.stoptb.ui.home_activity.home.ReferralIconsFragmentDirections
//import org.piramalswasthya.stoptb.helpers.isRegistrationOfficerRole
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.model.AppModule
import org.piramalswasthya.stoptb.model.AppRole
import org.piramalswasthya.stoptb.model.Permission
import org.piramalswasthya.stoptb.ui.volunteer.fragment.VolunteerHomeFragmentDirections
import javax.inject.Inject
@ActivityRetainedScoped
class IconDataset @Inject constructor(
    private val recordsRepo: RecordsRepo,
    private val preferenceDao: PreferenceDao,
    private val roleManager: RoleManager
) {
    /**
     * Single-role users see the original card set ([getSingleRoleIconDataset]). Multi-role
     * users see a narrower, role-exclusive set per active tab ([getMultiRoleIconDataset]) —
     * these are deliberately different card sets, not two views of the same data.
     */
    private fun canRegisterHousehold(): Boolean =
        roleManager.privilegesForActiveRole().householdPermission == Permission.FULL

    private fun doorLockIcon(resources: Resources) = Icon(
        R.drawable.ic_door_lock,
        resources.getString(R.string.icon_title_door_lock),
        resources.getString(R.string.home_card_door_lock_subtitle),
        recordsRepo.doorLockListCount,
        VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllHouseholdFragment(
            doorLockList = true
        )
    )

    /** Vulnerable Population / TPT-Eligible Groups list (STOP-771) — AllBenFragment source 11. */
    private fun vulnerablePopulationIcon(resources: Resources) = Icon(
        icon = R.drawable.ic_tpt_module,
        title = resources.getString(R.string.icon_title_vulnerable_population),
        subtitle = resources.getString(R.string.home_card_vulnerable_population_subtitle),
        count = null,
        navAction = VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllBenFragment(
            source = BenListAdapter.VULNERABLE_POPULATION_SOURCE,
            showContactTracingForms = true
        )
    )

    /** Home card for the Pending List; none until at least one of its lists is released. */
    private fun pendingListHomeIcon(resources: Resources): Icon? {
        if (PendingListConfig.RELEASED.isEmpty()) return null
        return Icon(
            R.drawable.ic_pending_actions,
            resources.getString(R.string.icon_title_pending_list),
            resources.getString(R.string.home_card_pending_list_subtitle),
            null,
            VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToPendingListIconsFragment()
        )
    }

    fun getVolunteerIconDataset(resources: Resources): List<Icon> {
        val isMultiRole = roleManager.assignedRoles.size > 1
        return if (isMultiRole) {
            getMultiRoleIconDataset(resources)
        } else {
            getSingleRoleIconDataset(resources)
        }
    }

    private fun getSingleRoleIconDataset(resources: Resources): List<Icon> {
        // Legacy, kept for reference:
//        val role = preferenceDao.getLoggedInUser()?.role
        val homeModules = roleManager.privilegesForActiveRole().homeModules
        // Household/Beneficiaries used to be unconditional here — every existing role
        // (Registrar/Nurse/Counsellor) always had both. Lab Technician is the first role
        // without Household access, so both are now gated on homeModules like everything else.
        val iconList = mutableListOf<Icon>()
        if (AppModule.HOUSEHOLD in homeModules) {
            iconList.add(
                Icon(
                    R.drawable.ic_household,
                    resources.getString(R.string.icon_title_household),
                    resources.getString(R.string.home_card_household_subtitle),
                    recordsRepo.hhListCount,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllHouseholdFragment()
                )
            )
            if (canRegisterHousehold()) iconList.add(doorLockIcon(resources))
        }
        if (AppModule.BENEFICIARIES in homeModules) {
            iconList.add(
                Icon(
                    R.drawable.ic_all_ben,
                    resources.getString(R.string.icon_title_ben),
                    resources.getString(R.string.home_card_all_ben_subtitle),
                    recordsRepo.allBenListCount,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllBenFragment()
                )
            )
        }
        if (AppModule.MISSING_DATA_BENEFICIARIES in homeModules) {
            iconList.add(
                Icon(
                    R.drawable.ic_all_ben,
                    resources.getString(R.string.icon_title_missing_data_ben),
                    resources.getString(R.string.home_card_missing_data_ben_subtitle),
                    recordsRepo.allMissingDataBenListCount,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToMissingDataBenFragment()
                )
            )
        }

//        if (role.isRegistrationOfficerRole() || role.isCounsellingOfficerRole() || role.isNurseRole()) {
        if (AppModule.NON_HOUSEHOLD in homeModules) {
            iconList.add(
                Icon(
                    R.drawable.icon_non_household,
                    resources.getString(R.string.icon_title_non_hh),
                    resources.getString(R.string.home_card_non_hh_subtitle),
                    recordsRepo.nonHHListCount,
                    VolunteerHomeFragmentDirections
                        .actionVolunteerHomeFragmentToNonHHFragment()
                )
            )

        }


//        if (role.isNurseRole() || role.isCounsellingOfficerRole()) {
        if (AppModule.TUBERCULOSIS in homeModules || AppModule.REFERRAL in homeModules) {
            if (AppModule.TUBERCULOSIS in homeModules) {
                iconList.add(
                    Icon(
                        R.drawable.ic_health_tuberculosis,
                        resources.getString(R.string.tuberculosis),
                        resources.getString(R.string.home_card_tb_subtitle),
                        null,
                        VolunteerHomeFragmentDirections
                            .actionVolunteerHomeFragmentToTbFragment()
                    )
                )
            }

            if (AppModule.REFERRAL in homeModules) {
                iconList.add(
                    Icon(
                        R.drawable.ic_referral_outline,
                        resources.getString(R.string.ncd_refer_list),
                        resources.getString(R.string.home_card_referral_subtitle),
                        null,
                        VolunteerHomeFragmentDirections
                            .actionVolunteerHomeFragmentToReferralIconsFragment()
                    )
                )
            }
        }
        if (AppModule.PENDING_LIST in homeModules) pendingListHomeIcon(resources)?.let(iconList::add)
        /*if (role.isCounsellingOfficerRole()) {
            iconList.removeAll { icon ->
                icon.title != resources.getString(R.string.tuberculosis)
            }
        }*/

        // Single-role path: activeRole IS the user's one role, so this is just "is this user
        // a Counsellor."
        val isCounsellingActive = roleManager.activeRole.value == AppRole.COUNSELING
        if (isCounsellingActive) {
            iconList.add(
                Icon(
                    R.drawable.ic_counselling_module,
                    resources.getString(R.string.icon_title_counselling_module),
                    resources.getString(R.string.home_card_counselling_module_subtitle),
                    null,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToTBConfirmedListFragment(
                        restrictToAction = "COUNSELLING"
                    )
                )
            )
        }
        if (isCounsellingActive) {
            iconList.add(
                Icon(
                    R.drawable.ic_contact_tracing_module,
                    resources.getString(R.string.icon_title_contact_tracing_module),
                    resources.getString(R.string.home_card_contact_tracing_module_subtitle),
                    null,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToTBConfirmedListFragment(
                        restrictToAction = "CONTACT_TRACING"
                    )
                )
            )
        }
        if (isCounsellingActive) {
            iconList.add(
                Icon(
                    R.drawable.ic_tb_treatment_follow_up_module,
                    resources.getString(R.string.icon_title_tb_followup_module),
                    resources.getString(R.string.home_card_tb_followup_module_subtitle),
                    null,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToTBConfirmedListFragment(
                        restrictToAction = "FOLLOW_UP"
                    )
                )
            )
        }
        if (isCounsellingActive) {
            iconList.add(
                Icon(
                    R.drawable.ic_tpt_module,
                    resources.getString(R.string.icon_title_tpt_module),
                    resources.getString(R.string.home_card_tpt_module_subtitle),
                    null,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllBenFragment(
                        source = 9,
                        showContactTracingForms = true
                    )
                )
            )
            // Counsellor-only, same as TPT / Contact Follow Up (STOP-771).
            iconList.add(vulnerablePopulationIcon(resources))
        }

        return iconList.apply {
            forEachIndexed { index, icon ->
                icon.colorPrimary = index % 2 == 0
            }
        }
    }

    /**
     * Multi-role bottom-nav tab card sets — each tab's own exclusive set (see
     * RoleManager.multiRoleHomeModulesFor() for the Counselling-tab dedup rule).
     */
    private fun getMultiRoleIconDataset(resources: Resources): List<Icon> {
        val modules = roleManager.multiRoleHomeModulesFor(roleManager.activeRole.value)
        val iconList = mutableListOf<Icon>()

        if (AppModule.HOUSEHOLD in modules) {
            iconList.add(
                Icon(
                    R.drawable.ic_household,
                    resources.getString(R.string.icon_title_household),
                    resources.getString(R.string.home_card_household_subtitle),
                    recordsRepo.hhListCount,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllHouseholdFragment()
                )
            )
            if (canRegisterHousehold()) iconList.add(doorLockIcon(resources))
        }
        if (AppModule.BENEFICIARIES in modules) {
            iconList.add(
                Icon(
                    R.drawable.ic_all_ben,
                    resources.getString(R.string.icon_title_ben),
                    resources.getString(R.string.home_card_all_ben_subtitle),
                    recordsRepo.allBenListCount,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllBenFragment()
                )
            )
        }
        if (AppModule.MISSING_DATA_BENEFICIARIES in modules) {
            iconList.add(
                Icon(
                    R.drawable.ic_all_ben,
                    resources.getString(R.string.icon_title_missing_data_ben),
                    resources.getString(R.string.home_card_missing_data_ben_subtitle),
                    recordsRepo.allMissingDataBenListCount,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToMissingDataBenFragment()
                )
            )
        }
        if (AppModule.NON_HOUSEHOLD in modules) {
            iconList.add(
                Icon(
                    R.drawable.icon_non_household,
                    resources.getString(R.string.icon_title_non_hh),
                    resources.getString(R.string.home_card_non_hh_subtitle),
                    recordsRepo.nonHHListCount,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToNonHHFragment()
                )
            )
        }
        if (AppModule.TUBERCULOSIS in modules) {
            iconList.add(
                Icon(
                    R.drawable.ic_health_tuberculosis,
                    resources.getString(R.string.tuberculosis),
                    resources.getString(R.string.home_card_tb_subtitle),
                    null,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToTbFragment()
                )
            )
        }
        if (AppModule.REFERRAL in modules) {
            iconList.add(
                Icon(
                    R.drawable.ic_referral_outline,
                    resources.getString(R.string.ncd_refer_list),
                    resources.getString(R.string.home_card_referral_subtitle),
                    null,
                    VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToReferralIconsFragment()
                )
            )
        }
        if (AppModule.PENDING_LIST in modules) pendingListHomeIcon(resources)?.let(iconList::add)
        if (AppModule.COUNSELLING in modules) {
            iconList.add(
                Icon(
                    icon = R.drawable.ic_counselling_module,
                    title = resources.getString(R.string.icon_title_counselling_module),
                    subtitle = resources.getString(R.string.home_card_counselling_module_subtitle),
                    count = null,
                    navAction = VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToTBConfirmedListFragment(
                        restrictToAction = "COUNSELLING"
                    )
                )
            )
        }
        if (AppModule.CONTACT_TRACING in modules) {
            iconList.add(
                Icon(
                    icon = R.drawable.ic_contact_tracing_module,
                    title = resources.getString(R.string.icon_title_contact_tracing_module),
                    subtitle = resources.getString(R.string.home_card_contact_tracing_module_subtitle),
                    count = null,
                    navAction = VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToTBConfirmedListFragment(
                        restrictToAction = "CONTACT_TRACING"
                    )
                )
            )
        }
        if (AppModule.TB_TREATMENT_FOLLOWUP in modules) {
            iconList.add(
                Icon(
                    icon = R.drawable.ic_tb_treatment_follow_up_module,
                    title = resources.getString(R.string.icon_title_tb_followup_module),
                    subtitle = resources.getString(R.string.home_card_tb_followup_module_subtitle),
                    count = null,
                    navAction = VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToTBConfirmedListFragment(
                        restrictToAction = "FOLLOW_UP"
                    )
                )
            )
        }
        if (AppModule.TPT in modules) {
            iconList.add(
                Icon(
                    icon = R.drawable.ic_tpt_module,
                    title = resources.getString(R.string.icon_title_tpt_module),
                    subtitle = resources.getString(R.string.home_card_tpt_module_subtitle),
                    count = null,
                    navAction = VolunteerHomeFragmentDirections.actionVolunteerHomeFragmentToAllBenFragment(
                        source = 9,
                        showContactTracingForms = true
                    )
                )
            )
            // Counsellor-only, same as TPT / Contact Follow Up (STOP-771).
            iconList.add(vulnerablePopulationIcon(resources))
        }

        return iconList.apply {
            forEachIndexed { index, icon ->
                icon.colorPrimary = index % 2 == 0
            }
        }
    }

    fun getCDDataset(resources: Resources): List<Icon> {
        val iconList = mutableListOf(
            Icon(
                R.drawable.ic__ncd_eligibility,
                resources.getString(R.string.symptomatic_screening),
                resources.getString(R.string.symptomatic_screening_subtitle),
                recordsRepo.tbScreeningListCount,
                CdFragmentDirections.actionCdFragmentToTBScreeningListFragment()
            ),
            Icon(
                R.drawable.ic__death,
                resources.getString(R.string.icon_title_ncd_tb_suspected),
                resources.getString(R.string.home_card_tb_suspected_short_subtitle),
                recordsRepo.tbSuspectedListCount,
                CdFragmentDirections.actionCdFragmentToTBSuspectedListFragment()
            ),
            Icon(
                icon = R.drawable.ic__death,
                title = resources.getString(R.string.icon_title_ncd_tb_confirmed),
                subtitle = resources.getString(R.string.home_card_tb_confirmed_short_subtitle),
                count = recordsRepo.tbConfirmedListCount,
                navAction = CdFragmentDirections.actionCdFragmentToTBConfirmedListFragment(
                    restrictToAction = "VIEW_ONLY"
                )
            ),
            Icon(
                icon = R.drawable.ic_health_medicines,
                title = resources.getString(R.string.icon_title_att_beneficiaries),
                subtitle = resources.getString(R.string.home_card_att_beneficiaries_subtitle),
                count = recordsRepo.attBeneficiariesListCount,
                navAction = CdFragmentDirections.actionCdFragmentToAllBenFragment(
                    source = BenListAdapter.ATT_BENEFICIARIES_SOURCE
                )
            )
        )
        /*if (role.isCounsellingOfficerRole()) {
            iconList.removeAll { icon ->
                icon.title != resources.getString(R.string.icon_title_ncd_tb_confirmed)
            }
        }*/
        return iconList.apply {
            forEachIndexed { index, icon ->
                icon.colorPrimary = index % 2 == 0
            }
        }
    }
    fun getReferralDataset(resources: Resources) = listOf(
        Icon(
            R.drawable.ic_health_xray,
            resources.getString(R.string.referral_digital_chest_xray),
            resources.getString(R.string.home_card_referral_subtitle),
            recordsRepo.digitalChestXrayReferralCount,
            ReferralIconsFragmentDirections.actionReferralIconsFragmentToAllBenFragment(6)
        ),
        Icon(
            R.drawable.ic_truenat_device,
            resources.getString(R.string.referral_true_nat),
            resources.getString(R.string.home_card_referral_subtitle),
            recordsRepo.trueNatReferralCount,
            ReferralIconsFragmentDirections.actionReferralIconsFragmentToAllBenFragment(7)
        ),
        Icon(
            R.drawable.ic_health_rural_post,
            resources.getString(R.string.referral_hwc),
            resources.getString(R.string.home_card_referral_subtitle),
            recordsRepo.hwcReferralCount,
            ReferralIconsFragmentDirections.actionReferralIconsFragmentToAllBenFragment(5)
        ),
        Icon(
            R.drawable.ic_health_test_tubes,
            resources.getString(R.string.referral_liquid_culture),
            resources.getString(R.string.home_card_referral_subtitle),
            recordsRepo.liquidCultureReferralCount,
            ReferralIconsFragmentDirections.actionReferralIconsFragmentToAllBenFragment(8)
        ),
        Icon(
            R.drawable.ic_clinical_assessment,
            resources.getString(R.string.referral_clinical_assessment),
            resources.getString(R.string.home_card_referral_subtitle),
            recordsRepo.clinicalAssessmentReferralCount,
            ReferralIconsFragmentDirections.actionReferralIconsFragmentToAllBenFragment(10)
        )
    ).apply {
        forEachIndexed { index, icon ->
            icon.colorPrimary = index % 2 == 0
        }
    }

    /** Cards of the Pending List screen: only the released lists, in screen order. */
    fun getPendingListDataset(resources: Resources): List<Icon> =
        PendingListConfig.releasedLists().map { list ->
            Icon(
                pendingListIcon(list),
                resources.getString(pendingListTitle(list)),
                resources.getString(pendingListSubtitle(list)),
                pendingListCount(list),
                PendingListIconsFragmentDirections.actionPendingListIconsFragmentToAllBenFragment(list.source)
            )
        }.apply {
            forEachIndexed { index, icon ->
                icon.colorPrimary = index % 2 == 0
            }
        }

    private fun pendingListCount(list: PendingList) = when (list) {
        PendingList.NAAT -> recordsRepo.pendingNaatCount
        PendingList.CHEST_XRAY -> recordsRepo.pendingXrayCount
        PendingList.SYMPTOMATIC -> recordsRepo.pendingSymptomaticCount
        PendingList.DR_TB -> recordsRepo.pendingDrTbCount
        PendingList.PRIORITY_VISITS -> recordsRepo.pendingPriorityVisitsCount
    }

    companion object {
        fun pendingListTitle(list: PendingList): Int = when (list) {
            PendingList.NAAT -> R.string.pending_list_naat
            PendingList.CHEST_XRAY -> R.string.referral_digital_chest_xray
            PendingList.SYMPTOMATIC -> R.string.pending_list_symptomatic
            PendingList.DR_TB -> R.string.pending_list_dr_tb
            PendingList.PRIORITY_VISITS -> R.string.pending_list_priority_visits
        }

        fun pendingListIcon(list: PendingList): Int = when (list) {
            PendingList.NAAT -> R.drawable.ic_truenat_device
            PendingList.CHEST_XRAY -> R.drawable.ic_health_xray
            PendingList.SYMPTOMATIC -> R.drawable.ic_pending_symptomatic
            PendingList.DR_TB -> R.drawable.ic_pending_dr_tb
            PendingList.PRIORITY_VISITS -> R.drawable.ic_pending_priority_visits
        }

        private fun pendingListSubtitle(list: PendingList): Int = when (list) {
            PendingList.NAAT -> R.string.pending_list_naat_subtitle
            PendingList.CHEST_XRAY -> R.string.pending_list_chest_xray_subtitle
            PendingList.SYMPTOMATIC -> R.string.pending_list_symptomatic_subtitle
            PendingList.DR_TB -> R.string.pending_list_dr_tb_subtitle
            PendingList.PRIORITY_VISITS -> R.string.pending_list_priority_visits_subtitle
        }
    }
}
