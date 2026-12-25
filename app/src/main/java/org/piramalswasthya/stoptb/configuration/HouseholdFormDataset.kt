package org.piramalswasthya.stoptb.configuration


import android.content.Context
import android.text.InputType
import com.google.gson.Gson
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.HouseholdAmenities
import org.piramalswasthya.stoptb.model.HouseholdCache
import org.piramalswasthya.stoptb.model.HouseholdDetails
import org.piramalswasthya.stoptb.model.HouseholdFamily
import org.piramalswasthya.stoptb.model.InputType.DROPDOWN
import org.piramalswasthya.stoptb.model.InputType.EDIT_TEXT
import org.piramalswasthya.stoptb.model.InputType.HEADLINE
import org.piramalswasthya.stoptb.model.InputType.RADIO
import org.piramalswasthya.stoptb.model.InputType.TEXT_VIEW
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.VillageDefaults
import timber.log.Timber
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HouseholdFormDataset(context: Context, language: Languages) : Dataset(context, language) {

    private val preferenceDao = PreferenceDao(context)
    // True when the selected village had no saved Residential Area, so the user picked one here
    private var isCapturingVillageDefaults = false
    // Edit mode: the household's own village and values, restored if the user switches back to that village
    private var savedRecordVillageId: Int? = null
    private var savedRecordValues: VillageDefaults? = null
    private var savedRecordOtherResidentialArea: String? = null
    // Village resolved when the user changed the dropdown; mapValues saves this same one
    private var villageChosenInForm: LocationEntity? = null
    companion object {
        private fun getCurrentDate(): String {
            val calendar = Calendar.getInstance()
            val mdFormat = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            return mdFormat.format(calendar.time)
        }

        private fun getCurrentTime(): String {
            val dateFormat: DateFormat = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)
            val date = Date()
            return dateFormat.format(date)
        }

        private fun getHHidFromUserId(userId: Int): Long {
            val date = getCurrentDate().replace("-", "")
            val time = getCurrentTime().replace(":", "")
            return (date + time + userId).toLong()
        }
    }


    private var villageEntities: List<LocationEntity> = emptyList()

    //////////////////////////////// First Page /////////////////////////////////////////

    private val familyHeading = FormElement(
        id = 17498,
        inputType = HEADLINE,
        title = resources.getString(R.string.nhhr_title_page_1),
        required = false,
        headingLine = false

    )

    private val totalMembersInHousehold = FormElement(
        id = 21,
        inputType = org.piramalswasthya.stoptb.model.InputType.NUMBER_PICKER,
        title = resources.getString(R.string.nhhr_total_members_hh),
        arrayId = -1,
        required = true,
        value = "0",
        etInputType = InputType.TYPE_CLASS_NUMBER, // whole numbers only, no decimal flag
        etMaxLength = 2,
        max = 99,
        min = 0,
        minToSubmit = 1
    )

    private var minRequiredMembers: Long = 1

    private val registeredAtCampSite = FormElement(
        id = 22,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_registered_camp_site),
        arrayId = R.array.nhhr_yes_no_array,
        entries = resources.getStringArray(R.array.nhhr_yes_no_array),
        required = true,
        hasDependants = true


    )

    private val updateLocationDetails = FormElement(
        id = 1060,
        inputType = RADIO,
        title = resources.getString(R.string.loc_cb_update_location),
        arrayId = R.array.nhhr_yes_no_array,
        entries = resources.getStringArray(R.array.nhhr_yes_no_array),
        required = false,
        hasDependants = true   // needed, otherwise the fragment listener never fires
    )

    private val firstNameHeadOfFamily = FormElement(
        id = 0,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_first_name_hof),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )

    private val lastNameHeadOfFamily = FormElement(
        id = 1,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_last_name_hof),
        arrayId = -1,
        required = true,
        allCaps = true,
        hasSpeechToText = true,
        etInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    )
    private val mobileNotAvailable = FormElement(
        id = 1002,
        inputType = org.piramalswasthya.stoptb.model.InputType.CHECKBOXES,
        title = resources.getString(R.string.mobile_number_not_available),
        arrayId = R.array.mobile_not_available_array,
        entries = resources.getStringArray(R.array.mobile_not_available_array),
        required = false, hasDependants = true
    )

    private val mobileNoHeadOfFamily = FormElement(
        id = 2,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_mob_no_hof),
        arrayId = -1,
        required = true,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        isMobileNumber = true,
        etMaxLength = 10,
        max = 9999999999,
        min = 6000000000
    )

    private fun isMobileNotAvailableChecked(): Boolean {
        val normalizedIndexes = getCheckboxIndexesFromValues(
            mobileNotAvailable.arrayId,
            mobileNotAvailable.value
        )
        return normalizedIndexes
            ?.split("|")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.contains(0) == true
    }
    private val houseNo = FormElement(
        id = 3,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_house_no),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val wardNo = FormElement(
        id = 4,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_ward_no),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val wardName = FormElement(
        id = 5,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_ward_name),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val mohallaName = FormElement(
        id = 6,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_mohalla_name),
        arrayId = -1,
        required = false,
        etMaxLength = 100
    )
    private val povertyLine = FormElement(
        id = 7,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_poverty_line),
        arrayId = R.array.nhhr_poverty_line_array,
        entries = resources.getStringArray(R.array.nhhr_poverty_line_array),
        required = true
    )


    private val address = FormElement(
        id = 24, inputType = EDIT_TEXT,
        title = resources.getString(R.string.ben_reg_address),
        arrayId = -1, required = true, etMaxLength = 2000
    )
    private val pinCode = FormElement(
        id = 25, inputType = EDIT_TEXT,
        title = resources.getString(R.string.str_pincode),
        arrayId = -1, required = true,
        etInputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL,
        etMaxLength = 6, min = 100000, max = 999999
    )
    private val villageHamlet = FormElement(
        id = 23, inputType = DROPDOWN,
        title = resources.getString(R.string.nbr_village),
        arrayId = -1, required = true
    )

    private fun setDefaultPovertyLineIfNeeded() {
        if (povertyLine.value.isNullOrBlank()) {
            povertyLine.value = povertyLine.entries?.lastOrNull()
        }
    }

    // Position of "Other" in nhhr_fuel_cooking_array (ID 8). Keep fixed: new fuels are appended after it.
    private val OTHER_FUEL_INDEX = 7

    private fun isOtherFuelSelected(): Boolean {
        val otherLabel = fuelForCooking.entries?.getOrNull(OTHER_FUEL_INDEX) ?: return false
        return fuelForCooking.value == otherLabel
    }

    private fun setDefaultRegisteredAtCampSiteIfNeeded() {
        if (registeredAtCampSite.value.isNullOrBlank()) {
            // entries = ["Yes", "No"] — default to "No"
            registeredAtCampSite.value = registeredAtCampSite.entries?.getOrNull(1)
        }
    }

    suspend fun setupPage(hh: HouseholdCache?,
                              villageNames: Array<String>? = null,
                              villageEntityList: List<LocationEntity> = emptyList(),
                              registeredMemberCount: Int = 0,
                              villageDefaults: VillageDefaults? = null
    ) {

        val list = mutableListOf<FormElement>()
        val firstPage by lazy {
            listOf(
                familyHeading,
                totalMembersInHousehold,
                registeredAtCampSite,
                firstNameHeadOfFamily,
                lastNameHeadOfFamily,
                mobileNotAvailable,
                mobileNoHeadOfFamily,
              //  houseNo,
              //  wardNo,
              //  wardName,
              //  mohallaName,
                povertyLine,
                address,
                pinCode,
                villageHamlet,
                residentialArea
            )
        }
        list.addAll(firstPage)


        this.villageEntities = villageEntityList
        villageNames?.let { villageHamlet.entries = it }
        villageHamlet.value = hh?.locationRecord?.village?.name ?: villageNames?.firstOrNull() ?: ""
        if (address.value.isNullOrBlank()) {
            address.value = villageHamlet.value
        }

        hh?.family?.let { saved ->
            // Total can never be edited below the members already registered — see isMemberLimitReached.
            minRequiredMembers = maxOf(1, registeredMemberCount.toLong())
            totalMembersInHousehold.min = minRequiredMembers
            totalMembersInHousehold.minToSubmit = minRequiredMembers
            totalMembersInHousehold.value =
                maxOf(saved.totalHhMembers ?: 0, minRequiredMembers.toInt()).toString()
            registeredAtCampSite.value = registeredAtCampSite.getStringFromPosition(saved.isRegisteredAtCampSiteId)
            firstNameHeadOfFamily.value = saved.familyHeadName
            lastNameHeadOfFamily.value = saved.familyName
            val isPlaceholderPhone = saved.familyHeadPhoneNo == 9999999999L
            mobileNoHeadOfFamily.value = saved.familyHeadPhoneNo?.toString()?.takeIf { !isPlaceholderPhone }
            mobileNotAvailable.value = if (isPlaceholderPhone) "0" else null
            // Same state as ticking the box, otherwise the empty disabled field blocks Submit on edit
            mobileNoHeadOfFamily.required = !isPlaceholderPhone
            mobileNotAvailable.isEnabled = false
            saved.familyHeadName?.takeIf { it.isNotEmpty() }?.let { firstNameHeadOfFamily.inputType = TEXT_VIEW }
            saved.familyName?.takeIf { it.isNotEmpty() }?.let { lastNameHeadOfFamily.inputType = TEXT_VIEW }
            saved.familyHeadPhoneNo.takeIf { it != null }?.let { mobileNoHeadOfFamily.inputType = TEXT_VIEW }
//            houseNo.value = saved.houseNo
//            wardNo.value = saved.wardNo
//            wardName.value = saved.wardName
//            mohallaName.value = saved.mohallaName
            povertyLine.value = povertyLine.getStringFromPosition(saved.povertyLineId)
            address.value = saved.address?.takeIf { it.isNotBlank() } ?: villageHamlet.value
            pinCode.value = saved.pinCode?.trim()?.takeIf { it.isNotEmpty() }
        }
        setDefaultPovertyLineIfNeeded()
        setDefaultRegisteredAtCampSiteIfNeeded()


        val secondPage =
            listOf(
                houseHoldDetails, typeOfHouse, houseOwnership
            )
        list.addAll(secondPage)
        hh?.details?.let { saved ->
            residentialArea.value = residentialArea.getStringFromPosition(saved.residentialAreaId)
            otherResidentialArea.value = saved.otherResidentialArea
            // Legacy: pehle index 3 = "Other". Ab 3 = Pucca Stone and Mortar, Other = index 4.
            val isLegacyOther = saved.houseTypeId == 3 &&
                    saved.houseType.equals("Other", ignoreCase = true)
            typeOfHouse.value =
                if (isLegacyOther) typeOfHouse.entries?.last()
                else typeOfHouse.getStringFromPosition(saved.houseTypeId)
            otherTypeOfHouse.value = saved.otherHouseType
            houseOwnership.value = houseOwnership.getStringFromPosition(saved.isHouseOwnedId)
        }
        if (hh != null && hh.householdId != 0L) {
            val recordPinCode = hh.family?.pinCode?.trim()?.takeIf { it.isNotEmpty() }
                ?: villageDefaults?.pinCode?.trim()?.takeIf { villageDefaults.hasPinCode }
            val recordValues = VillageDefaults(
                pinCode = recordPinCode,
                residentialAreaId = hh.details?.residentialAreaId ?: 0
            )
            savedRecordVillageId = hh.locationRecord.village.id
            savedRecordValues = recordValues
            savedRecordOtherResidentialArea = hh.details?.otherResidentialArea
            pinCode.value = recordPinCode
            if (recordValues.hasPinCode) pinCode.inputType = TEXT_VIEW
            if (recordValues.hasResidentialArea) residentialArea.inputType = TEXT_VIEW
            // Saved before Residential Area was required: ask for it, otherwise saving would clear it on every member
            else residentialArea.required = true
            isCapturingVillageDefaults = !recordValues.hasPinCode || !recordValues.hasResidentialArea
        } else {
            // New household: Pincode & Residential Area come from the village (captured once on the location screen).
            // A value the village doesn't have yet but a draft restored is kept, and remembered for the village on save.
            applyVillageDefaults(villageDefaults, keepEnteredValues = true)
        }
        if (residentialArea.value == residentialArea.entries!!.last()) {
            list.add(list.indexOf(residentialArea) + 1, otherResidentialArea)
        }
        if (typeOfHouse.value == typeOfHouse.entries!!.last()) {
            list.add(list.indexOf(typeOfHouse) + 1, otherTypeOfHouse)
        }
        val thirdPage =
            listOf(
                houseHoldDAmenities,
                separateKitchen,
                fuelForCooking,
                sourceOfWater,
                sourceOfElectricity,
                availOfToilet
            )
        list.addAll(thirdPage)
        hh?.amenities?.let { saved ->
            separateKitchen.value = separateKitchen.getStringFromPosition(saved.separateKitchenId)
            fuelForCooking.value = fuelForCooking.getStringFromPosition(saved.fuelUsedId)
            otherFuelForCooking.value = saved.otherFuelUsed
            sourceOfWater.setSavedChoice(saved.sourceOfDrinkingWaterId, saved.sourceOfDrinkingWater)
            otherSourceOfWater.value = saved.otherSourceOfDrinkingWater
            sourceOfElectricity.setSavedChoice(
                saved.availabilityOfElectricityId,
                saved.availabilityOfElectricity
            )
            otherSourceOfElectricity.value = saved.otherAvailabilityOfElectricity
            availOfToilet.setSavedChoice(saved.availabilityOfToiletId, saved.availabilityOfToilet)
            otherAvailOfToilet.value = saved.otherAvailabilityOfToilet
        }
        if (isOtherFuelSelected()) {
            list.add(list.indexOf(fuelForCooking) + 1, otherFuelForCooking)
        }
        if (sourceOfWater.value == sourceOfWater.entries!!.last()) {
            list.add(list.indexOf(sourceOfWater) + 1, otherSourceOfWater)
        }
        if (sourceOfElectricity.value == sourceOfElectricity.entries!!.last()) {
            list.add(list.indexOf(sourceOfElectricity) + 1, otherSourceOfElectricity)
        }
        if (availOfToilet.value == availOfToilet.entries!!.last()) {
            list.add(list.indexOf(availOfToilet) + 1, otherAvailOfToilet)
        }
        // Only for already-saved households: ask whether to update the location (default "No")
        if (hh != null && hh.householdId != 0L) {
            updateLocationDetails.value = updateLocationDetails.entries?.getOrNull(1)
            list.add(updateLocationDetails)
        }
        setUpPage(list)
    }

    suspend fun setFirstPage(family: HouseholdFamily?) {
        val firstPage by lazy {
            listOf(
                firstNameHeadOfFamily,
                lastNameHeadOfFamily,
                mobileNotAvailable,
                mobileNoHeadOfFamily,
//                houseNo,
//                wardNo,
//                wardName,
//                mohallaName,
                povertyLine
            )
        }
        setUpPage(firstPage)
        family?.let { saved ->
            firstNameHeadOfFamily.value = saved.familyHeadName
            lastNameHeadOfFamily.value = saved.familyName
            val isPlaceholderPhone = saved.familyHeadPhoneNo == 9999999999L
            mobileNoHeadOfFamily.value = saved.familyHeadPhoneNo?.toString()?.takeIf { !isPlaceholderPhone }
            mobileNotAvailable.value = if (isPlaceholderPhone) "0" else null
//            houseNo.value = saved.houseNo
//            wardNo.value = saved.wardNo
//            wardName.value = saved.wardName
//            mohallaName.value = saved.mohallaName
            povertyLine.value = povertyLine.getStringFromPosition(saved.povertyLineId)
        }
        setDefaultPovertyLineIfNeeded()
    }

//////////////////////////////// Second Page /////////////////////////////////////////

    private val houseHoldDetails = FormElement(
        id = 17498,
        inputType = HEADLINE,
        title = resources.getString(R.string.nhhr_title_page_2),
        required = false
    )

    private val residentialArea = FormElement(
        id = 8,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_type_residential_area),
        arrayId = R.array.nbr_residential_area_array,
        entries = resources.getStringArray(R.array.nbr_residential_area_array),
        required = false,
        hasDependants = true
    )


    private val otherResidentialArea = FormElement(
        id = 9,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_type_residential_area_other),
        arrayId = -1,
        required = true,
        etMaxLength = 100
    )

    private val typeOfHouse = FormElement(
        id = 10,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_type_of_house),
        arrayId = R.array.nhhr_type_of_house_array,
        entries = resources.getStringArray(R.array.nhhr_type_of_house_array),
        required = true,
        hasDependants = true
    )

    private val otherTypeOfHouse = FormElement(
        id = 1061,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_type_of_house_other),
        arrayId = -1,
        required = true,
        hasSpeechToText = true,
        etMaxLength = 50,
        etInputType = InputType.TYPE_CLASS_TEXT
    )

    private val houseOwnership = FormElement(
        id = 11,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_house_own),
        arrayId = R.array.nhhr_house_own_array,
        entries = resources.getStringArray(R.array.nhhr_house_own_array),
        required = true
    )


    suspend fun setSecondPage(details: HouseholdDetails?) {
        val secondPage by lazy {
            listOf(
                residentialArea, typeOfHouse, houseOwnership
            )
        }
        val list = secondPage.toMutableList()
        details?.let { saved ->
            residentialArea.value = residentialArea.getStringFromPosition(saved.residentialAreaId)
            otherResidentialArea.value = saved.otherResidentialArea
            // Legacy: pehle index 3 = "Other". Ab 3 = Pucca Stone and Mortar, Other = index 4.
            val isLegacyOther = saved.houseTypeId == 3 &&
                    saved.houseType.equals("Other", ignoreCase = true)
            typeOfHouse.value =
                if (isLegacyOther) typeOfHouse.entries?.last()
                else typeOfHouse.getStringFromPosition(saved.houseTypeId)
            otherTypeOfHouse.value = saved.otherHouseType
            houseOwnership.value = houseOwnership.getStringFromPosition(saved.isHouseOwnedId)
        }
        if (residentialArea.value == residentialArea.entries!!.last()) {
            list.add(list.indexOf(residentialArea) + 1, otherResidentialArea)
        }
        if (typeOfHouse.value == typeOfHouse.entries!!.last()) {
            list.add(list.indexOf(typeOfHouse) + 1, otherTypeOfHouse)
        }
        setUpPage(list)
    }


//////////////////////////////// Third Page /////////////////////////////////////////

    private val houseHoldDAmenities = FormElement(
        id = 17498,
        inputType = HEADLINE,
        title = resources.getString(R.string.nhhr_title_page_3),
        required = false
    )

    private val separateKitchen = FormElement(
        id = 12,
        inputType = RADIO,
        title = resources.getString(R.string.nhhr_separate_kitchen),
        arrayId = R.array.nhhr_separate_kitchen_array,
        entries = resources.getStringArray(R.array.nhhr_separate_kitchen_array),
        required = false
    )

    private val fuelForCooking = FormElement(
        id = 13,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_fuel_cooking),
        arrayId = R.array.nhhr_fuel_cooking_array,
        entries = resources.getStringArray(R.array.nhhr_fuel_cooking_array),
        required = true,
        hasDependants = true,
    )

    private val otherFuelForCooking = FormElement(
        id = 14,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_fuel_cooking_other),
        arrayId = -1,
        required = true,
        etMaxLength = 100
    )


    private val sourceOfWater = FormElement(
        id = 15,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_primary_water),
        arrayId = R.array.nhhr_primary_water_array,
        entries = resources.getStringArray(R.array.nhhr_primary_water_array),
        required = true,
        hasDependants = true,
    )

    private val otherSourceOfWater = FormElement(
        id = 16,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_primary_water_other),
        arrayId = -1,
        required = true,
        hasSpeechToText = true,
        isAlphabetsOnly = true,
        etMaxLength = 50
    )


    private val sourceOfElectricity = FormElement(
        id = 17,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_avail_electricity),
        arrayId = R.array.nhhr_avail_electricity_array,
        entries = resources.getStringArray(R.array.nhhr_avail_electricity_array),
        required = true,
        hasDependants = true
    )

    private val otherSourceOfElectricity = FormElement(
        id = 18,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_avail_electricity_other),
        arrayId = -1,
        required = true,
        hasSpeechToText = true,
        isAlphabetsOnly = true,
        etMaxLength = 50
    )


    private val availOfToilet = FormElement(
        id = 19,
        inputType = DROPDOWN,
        title = resources.getString(R.string.nhhr_avail_toilet),
        arrayId = R.array.nhhr_avail_toilet_array,
        entries = resources.getStringArray(R.array.nhhr_avail_toilet_array),
        required = true,
        hasDependants = true,
    )

    private val otherAvailOfToilet = FormElement(
        id = 20,
        inputType = EDIT_TEXT,
        title = resources.getString(R.string.nhhr_avail_toilet_other),
        arrayId = -1,
        required = true,
        hasSpeechToText = true,
        isAlphabetsOnly = true,
        etMaxLength = 50
    )


    suspend fun setThirdPage(amenities: HouseholdAmenities?) {
        val thirdPage =
            listOf(
                separateKitchen, fuelForCooking, sourceOfWater, sourceOfElectricity, availOfToilet
            )
        val list = thirdPage.toMutableList()
        amenities?.let { saved ->
            separateKitchen.value = separateKitchen.getStringFromPosition(saved.separateKitchenId)
            fuelForCooking.value = fuelForCooking.getStringFromPosition(saved.fuelUsedId)
            otherFuelForCooking.value = saved.otherFuelUsed
            sourceOfWater.setSavedChoice(saved.sourceOfDrinkingWaterId, saved.sourceOfDrinkingWater)
            otherSourceOfWater.value = saved.otherSourceOfDrinkingWater
            sourceOfElectricity.setSavedChoice(
                saved.availabilityOfElectricityId,
                saved.availabilityOfElectricity
            )
            otherSourceOfElectricity.value = saved.otherAvailabilityOfElectricity
            availOfToilet.setSavedChoice(saved.availabilityOfToiletId, saved.availabilityOfToilet)
            otherAvailOfToilet.value = saved.otherAvailabilityOfToilet
        }
        if (isOtherFuelSelected()) {
            list.add(list.indexOf(fuelForCooking) + 1, otherFuelForCooking)
        }
        if (sourceOfWater.value == sourceOfWater.entries!!.last()) {
            list.add(list.indexOf(sourceOfWater) + 1, otherSourceOfWater)
        }
        if (sourceOfElectricity.value == sourceOfElectricity.entries!!.last()) {
            list.add(list.indexOf(sourceOfElectricity) + 1, otherSourceOfElectricity)
        }
        if (availOfToilet.value == availOfToilet.entries!!.last()) {
            list.add(list.indexOf(availOfToilet) + 1, otherAvailOfToilet)
        }

        setUpPage(list)
    }

    private val legacyChoiceLabels = mapOf(
        "hand pump inside house" to "Handpump Inside House",
        "hand pump outside of house" to "Handpump Outside House"
    )

    private fun FormElement.isLastSelected(): Boolean = value != null && value == entries?.lastOrNull()

    private fun FormElement.setSavedChoice(position: Int, savedLabel: String?) {
        value = savedLabel
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            ?.let { resolveLocalizedChoice(arrayId, it) }
            ?: getStringFromPosition(position)
    }

    private fun resolveLocalizedChoice(arrayId: Int, label: String): String? {
        if (arrayId <= 0) return null
        val englishArray = englishResources.getStringArray(arrayId)
        val localizedArray = resources.getStringArray(arrayId)
        val candidates = listOf(label, legacyChoiceLabels[label.trim().lowercase()]).filterNotNull()
        for (candidate in candidates) {
            val englishIndex = englishArray.indexOfFirst { it.equals(candidate, ignoreCase = true) }
            if (englishIndex >= 0) return localizedArray.getOrNull(englishIndex)
            val localIndex = localizedArray.indexOfFirst { it.equals(candidate, ignoreCase = true) }
            if (localIndex >= 0) return localizedArray[localIndex]
        }
        return null
    }

    private fun validateAlphabetsOnly(formElement: FormElement): Int {
        val value = formElement.value
        if (value.isNullOrBlank() || value.none { it.isLetter() }) {
            formElement.errorText = if (formElement.required) {
                resources.getString(R.string.form_input_empty_error)
            } else {
                null
            }
            return -1
        }
        formElement.errorText = if (value.all { it.isAlphabetOrSpace() }) {
            null
        } else {
            resources.getString(R.string.form_input_alphabet_space_only_error)
        }
        return -1
    }

    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int {
        return when (formId) {
            totalMembersInHousehold.id -> {
                // These checks allow 0, so they would drop the Submit error while it still applies.
                val submitError = totalMembersInHousehold.errorText
                    ?.takeIf { totalMembersInHousehold.isBelowSubmitMinimum() }
                validateEmptyOnEditText(totalMembersInHousehold)
                validateIntMinMax(totalMembersInHousehold)
                submitError?.let { totalMembersInHousehold.errorText = it }
                -1
            }
            firstNameHeadOfFamily.id -> {
                validateEmptyOnEditText(firstNameHeadOfFamily)
                 //  validateAllCapsOrSpaceOnEditText(firstNameHeadOfFamily)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(firstNameHeadOfFamily)
            }
            /*These validations commented because Hindi and Asamese language name and sirname should store in db
            *
            * */
            lastNameHeadOfFamily.id ->{
                Timber.d("LastName validation triggered")
                validateEmptyOnEditText(lastNameHeadOfFamily)
            // validateAllCapsOrSpaceOnEditText(lastNameHeadOfFamily)
                validateAllCapsOrSpaceOnEditTextWithHindiEnabled(lastNameHeadOfFamily)

            }
            mobileNoHeadOfFamily.id -> {
                if (isMobileNotAvailableChecked()) {
                    mobileNoHeadOfFamily.errorText = null
                    return -1
                }
                validateEmptyOnEditText(mobileNoHeadOfFamily)
                validateMobileNumberOnEditText(mobileNoHeadOfFamily)
            }

            mobileNotAvailable.id -> {
                val isChecked = index >= 0
                if (isChecked) {
                    mobileNotAvailable.value = "0"
                    mobileNoHeadOfFamily.required = false
                    mobileNoHeadOfFamily.value = null
                    mobileNoHeadOfFamily.errorText = null
                    mobileNoHeadOfFamily.isEnabled = false
                } else {
                    mobileNotAvailable.value = null
                    mobileNoHeadOfFamily.required = true
                    mobileNoHeadOfFamily.isEnabled = true
                    mobileNoHeadOfFamily.value = null
                    mobileNoHeadOfFamily.errorText = null
                }
                return 1
            }

            residentialArea.id -> triggerDependants(
                source = residentialArea,
                passedIndex = index,
                triggerIndex = residentialArea.entries!!.size - 1,
                target = otherResidentialArea
            )

            fuelForCooking.id -> triggerDependants(
                source = fuelForCooking,
                passedIndex = index,
                triggerIndex = OTHER_FUEL_INDEX,
                target = otherFuelForCooking
            )

            sourceOfWater.id -> triggerDependants(
                source = sourceOfWater,
                passedIndex = index,
                triggerIndex = sourceOfWater.entries!!.size - 1,
                target = otherSourceOfWater
            )

            sourceOfElectricity.id -> triggerDependants(
                source = sourceOfElectricity,
                passedIndex = index,
                triggerIndex = sourceOfElectricity.entries!!.size - 1,
                target = otherSourceOfElectricity
            )

            availOfToilet.id -> triggerDependants(
                source = availOfToilet,
                passedIndex = index,
                triggerIndex = availOfToilet.entries!!.size - 1,
                target = otherAvailOfToilet
            )

            otherResidentialArea.id -> {
                validateEmptyOnEditText(otherResidentialArea)
                //validateAllAlphabetsSpaceOnEditText(otherResidentialArea)
            }

            otherFuelForCooking.id -> {
                validateEmptyOnEditText(otherFuelForCooking)
                //validateAllAlphabetsSpaceOnEditText(otherFuelForCooking)
            }

            otherSourceOfWater.id -> validateAlphabetsOnly(otherSourceOfWater)

            otherSourceOfElectricity.id -> validateAlphabetsOnly(otherSourceOfElectricity)

            otherAvailOfToilet.id -> validateAlphabetsOnly(otherAvailOfToilet)

            address.id -> validateEmptyOnEditText(address)
            pinCode.id -> validatePincodeOnEditText(pinCode)
            villageHamlet.id -> {
                Timber.d("Selected village = ${villageHamlet.value}")

                address.value = villageHamlet.value
                validateEmptyOnEditText(address)

                // Pincode & Residential Area belong to the village: reset and refill from the new village's saved
                // values, or leave blank for the user to capture.
                // Same resolution as mapValues: the household's own village first when names repeat
                val selectedVillage =
                    villageEntities.find { it.name == villageHamlet.value && it.id == savedRecordVillageId }
                        ?: villageEntities.find { it.name == villageHamlet.value }
                villageChosenInForm = selectedVillage
                if (selectedVillage != null && selectedVillage.id == savedRecordVillageId) {
                    // Back to the household's own village (edit) → its own saved value, not the village's current one
                    applyVillageDefaults(savedRecordValues)
                    otherResidentialArea.value = savedRecordOtherResidentialArea
                } else {
                    applyVillageDefaults(selectedVillage?.let { preferenceDao.getVillageDefaults(it.id) })
                }
                triggerDependants(
                    source = residentialArea,
                    passedIndex = residentialArea.entries!!.indexOf(residentialArea.value),
                    triggerIndex = residentialArea.entries!!.size - 1,
                    target = otherResidentialArea
                )

                return getIndexOfElement(address)
            }

            typeOfHouse.id -> triggerDependants(
                source = typeOfHouse,
                passedIndex = index,
                triggerIndex = typeOfHouse.entries!!.size - 1,
                target = otherTypeOfHouse
            )

            otherTypeOfHouse.id -> {
                validateEmptyOnEditText(otherTypeOfHouse)
                val text = otherTypeOfHouse.value.orEmpty()
                if (text.isNotEmpty() && !Regex("^[\\p{L}\\p{M} ]+$").matches(text)) {
                    otherTypeOfHouse.errorText =
                        resources.getString(R.string.form_input_alphabet_space_only_error)
                    -1
                } else {
                    otherTypeOfHouse.errorText = null
                    -1
                }
            }

            else -> -1
        }
    }

    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        when (pageNumber) {
            1 -> {
                mapValuesForPage1(cacheModel)
            }

            2 -> {
                mapValuesForPage2(cacheModel)
            }

            3 -> {
                mapValuesForPage3(cacheModel)
            }
        }

    }

    private fun mapValuesForPage1(cacheModel: FormDataModel) {
        val family = HouseholdFamily()

        family.let { family ->
            family.familyHeadName = firstNameHeadOfFamily.value
            family.totalHhMembers = totalMembersInHousehold.value?.toIntOrNull()
            family.isRegisteredAtCampSiteId = registeredAtCampSite.getPosition()
            family.isRegisteredAtCampSite = registeredAtCampSite.getEnglishStringFromPosition(family.isRegisteredAtCampSiteId)
            family.familyName = lastNameHeadOfFamily.value
            family.familyHeadPhoneNo =  mobileNoHeadOfFamily.value?.toLongOrNull() ?: 9999999999L
//            family.houseNo = houseNo.value
//            family.wardNo = wardNo.value
//            family.wardName = wardName.value
//            family.mohallaName = mohallaName.value
            family.povertyLineId = povertyLine.getPosition()
            family.povertyLine =
                povertyLine.getEnglishStringFromPosition(family.povertyLineId)
            family.address = address.value              // ADD
            family.pinCode = pinCode.value?.trim()?.takeIf { it.isNotEmpty() }
        }
        (cacheModel as HouseholdCache).family = family

        Timber.d("===== PAGE 1 MAPPED =====")
        Timber.d("family = ${Gson().toJson(family)}")

        // ADD — resolve village name back to its entity, update locationRecord
        villageHamlet.value?.let { selectedName ->
            // Prefer the village resolved in the form, then the household's own village with that name:
            // two villages can share a name, and the first match would silently move the household
            val existingId = cacheModel.locationRecord.village.id
            val selectedVillage =
                villageChosenInForm?.takeIf { it.name == selectedName }
                    ?: villageEntities.find { it.name == selectedName && it.id == existingId }
                    ?: villageEntities.find { it.name == selectedName }
            selectedVillage?.let {
                cacheModel.locationRecord = cacheModel.locationRecord.copy(village = it)
            }
        }
    }

    /**
     * Fills Pincode / Residential Area from the village's saved values and locks them; a value the village
     * doesn't have is left blank (or, with [keepEnteredValues], as restored from a draft), editable and
     * required, and remembered for the village on save.
     */
    private fun applyVillageDefaults(villageDefaults: VillageDefaults?, keepEnteredValues: Boolean = false) {
        val savedPinCode = villageDefaults?.pinCode?.trim()?.takeIf { villageDefaults.hasPinCode }
        pinCode.value = savedPinCode ?: pinCode.value?.takeIf { keepEnteredValues }
        pinCode.errorText = null
        pinCode.inputType = if (savedPinCode != null) TEXT_VIEW else EDIT_TEXT
        pinCode.required = true

        val savedResidentialArea = villageDefaults?.residentialAreaId
            ?.takeIf { villageDefaults.hasResidentialArea }
            ?.let { residentialArea.getStringFromPosition(it) }
        if (savedResidentialArea != null || !keepEnteredValues) {
            residentialArea.value = savedResidentialArea
            otherResidentialArea.value = null
        }
        residentialArea.errorText = null
        residentialArea.inputType = if (savedResidentialArea != null) TEXT_VIEW else DROPDOWN
        residentialArea.required = true
        isCapturingVillageDefaults = savedPinCode == null || savedResidentialArea == null
    }

    /** Values the user captured for a village that had none saved; null when nothing new was captured. */
    fun getCapturedVillageDefaults(): VillageDefaults? {
        if (!isCapturingVillageDefaults) return null
        return VillageDefaults(
            pinCode = pinCode.value?.trim()?.takeIf { VillageDefaults.isValidPinCode(it) },
            residentialAreaId = residentialArea.getPosition()
        )
    }

    private fun mapValuesForPage2(cacheModel: FormDataModel) {
        val details = HouseholdDetails()
        details.let { details ->
            details.residentialAreaId = residentialArea.getPosition()
            details.residentialArea =
                residentialArea.getEnglishStringFromPosition(details.residentialAreaId)
            details.otherResidentialArea = otherResidentialArea.value
            details.houseTypeId = typeOfHouse.getPosition()
            details.houseType = typeOfHouse.getEnglishStringFromPosition(details.houseTypeId)
            details.otherHouseType =
                if (typeOfHouse.value == typeOfHouse.entries!!.last())
                    otherTypeOfHouse.value?.trim()
                else null
            details.isHouseOwnedId = houseOwnership.getPosition()
            details.isHouseOwned =
                houseOwnership.getEnglishStringFromPosition(details.isHouseOwnedId)
        }
        (cacheModel as HouseholdCache).details = details
    }

    private fun mapValuesForPage3(cacheModel: FormDataModel) {
        val amenity = HouseholdAmenities()
        amenity.let { amenities ->
            amenities.separateKitchenId = separateKitchen.getPosition()
            amenities.separateKitchen =
                separateKitchen.getEnglishStringFromPosition(amenities.separateKitchenId)


            amenities.fuelUsedId = fuelForCooking.getPosition()
            amenities.fuelUsed = fuelForCooking.getEnglishStringFromPosition(amenities.fuelUsedId)
            amenities.otherFuelUsed = otherFuelForCooking.value.takeIf { isOtherFuelSelected() }

            amenities.sourceOfDrinkingWaterId = sourceOfWater.getPosition()
            amenities.sourceOfDrinkingWater =
                sourceOfWater.getEnglishStringFromPosition(amenities.sourceOfDrinkingWaterId)
            amenities.otherSourceOfDrinkingWater =
                otherSourceOfWater.value.takeIf { sourceOfWater.isLastSelected() }

            amenities.availabilityOfElectricityId = sourceOfElectricity.getPosition()
            amenities.availabilityOfElectricity =
                sourceOfElectricity.getEnglishStringFromPosition(amenities.availabilityOfElectricityId)
            amenities.otherAvailabilityOfElectricity =
                otherSourceOfElectricity.value.takeIf { sourceOfElectricity.isLastSelected() }

            amenities.availabilityOfToiletId = availOfToilet.getPosition()
            amenities.availabilityOfToilet =
                availOfToilet.getEnglishStringFromPosition(amenities.availabilityOfToiletId)
            amenities.otherAvailabilityOfToilet =
                otherAvailOfToilet.value.takeIf { availOfToilet.isLastSelected() }
        }
        (cacheModel as HouseholdCache).apply {
            this.amenities = amenity
        }
    }

    fun freezeHouseholdId(household: HouseholdCache, userId: Int) {
        household.householdId = getHHidFromUserId(userId)
    }

    fun getTotalMembers(): Int = totalMembersInHousehold.value?.toIntOrNull() ?: 0

    fun isTotalMembersValid(): Boolean = getTotalMembers() >= minRequiredMembers

    fun getMinRequiredMembers(): Int = minRequiredMembers.toInt()

    fun getMaxMembers(): Int = totalMembersInHousehold.max?.toInt() ?: 99

    /** Returns the row to redraw. */
    fun setTotalMembersError(): Int {
        totalMembersInHousehold.errorText = resources.getString(
            R.string.nhhr_total_members_range_error, getMinRequiredMembers(), getMaxMembers()
        )
        return getIndexById(totalMembersInHousehold.id)
    }

    /** Returns the row to redraw, or -1 if there was no error. */
    fun clearTotalMembersError(): Int {
        if (totalMembersInHousehold.errorText == null) return -1
        totalMembersInHousehold.errorText = null
        return getIndexById(totalMembersInHousehold.id)
    }

    fun isRegisteredAtCampSite(): Boolean = registeredAtCampSite.getPosition() == 0 // entries = [Yes, No]

    fun enableEditMode() {
        if (firstNameHeadOfFamily.inputType == TEXT_VIEW) firstNameHeadOfFamily.inputType = EDIT_TEXT
        if (lastNameHeadOfFamily.inputType == TEXT_VIEW) lastNameHeadOfFamily.inputType = EDIT_TEXT
        if (mobileNoHeadOfFamily.inputType == TEXT_VIEW) mobileNoHeadOfFamily.inputType = EDIT_TEXT
        mobileNotAvailable.isEnabled = true
        mobileNoHeadOfFamily.isEnabled = !isMobileNotAvailableChecked()
        mobileNoHeadOfFamily.required = !isMobileNotAvailableChecked()
    }
}
