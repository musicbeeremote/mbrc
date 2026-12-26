package com.kelsos.mbrc.feature.content.radio

import com.kelsos.mbrc.core.common.catalog.CatalogStation
import com.kelsos.mbrc.core.common.data.Mapper
import com.kelsos.mbrc.core.data.radio.RadioStation
import com.kelsos.mbrc.core.data.radio.RadioStationEntity

object CatalogStationMapper : Mapper<CatalogStation, RadioStationEntity> {
  override fun map(from: CatalogStation): RadioStationEntity =
    RadioStationEntity(from.name, from.source.value)
}

object RadioDaoMapper : Mapper<RadioStationEntity, RadioStation> {
  override fun map(from: RadioStationEntity): RadioStation = RadioStation(
    name = from.name,
    url = from.url,
    id = from.id
  )
}

fun CatalogStation.toEntity(): RadioStationEntity = CatalogStationMapper.map(this)

fun RadioStationEntity.toRadioStation(): RadioStation = RadioDaoMapper.map(this)
