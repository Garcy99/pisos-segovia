package com.garcy.pisossegovia

import com.garcy.pisossegovia.data.Catastro
import com.garcy.pisossegovia.data.CatastroResult
import com.garcy.pisossegovia.data.Filters
import com.garcy.pisossegovia.data.Listing
import com.garcy.pisossegovia.data.matches
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Respuestas con el formato real, datos inventados, del servicio del Catastro (recortadas). */
class CatastroTest {
    @Test fun ficha() {
        val r = Catastro.parse("""<consulta_dnp><bico><bi><idbi><rc><pc1>1234567</pc1><pc2>AB1234C</pc2><car>0002</car><cc1>O</cc1><cc2>A</cc2></rc></idbi>
            <ldt>CL INVENTADA 1 Pl:01 Pt:01</ldt><debi><luso>Residencial</luso><sfc>125</sfc><ant>1980</ant></debi></bi></bico></consulta_dnp>""") as CatastroResult.Detail
        assertEquals("1234567AB1234C0002OA", r.info.rc)
        assertEquals(125, r.info.area)
        assertEquals(1980, r.info.year)
    }

    @Test fun edificioConVariasViviendas() {
        val u = """<rcdnp><rc><pc1>7654321</pc1><pc2>CD5678E</pc2><car>0004</car><cc1>A</cc1><cc2>B</cc2></rc><loint><pt>01</pt><pu>02</pu></loint></rcdnp>"""
        val r = Catastro.parse("<lrcdnp>$u$u</lrcdnp>") as CatastroResult.Units
        assertEquals(2, r.units.size)
        assertEquals("Planta 01 · Puerta 02", r.units[0].label)
        assertEquals(20, r.units[0].rc.length)
    }

    @Test fun error() {
        val r = Catastro.parse("<lerr><err><cod>5</cod><des>NO EXISTE NINGÚN INMUEBLE</des></err></lerr>") as CatastroResult.Failure
        assertEquals("No existe ningún inmueble", r.msg)
    }

    @Test fun calles() {
        assertEquals(listOf("CL" to "REAL ALTA", "CL" to "REAL BAJA"),
            Catastro.parseStreets("<calle><dir><tv>CL</tv><nv>REAL ALTA</nv></dir></calle><calle><dir><tv>CL</tv> <nv>REAL BAJA</nv></dir></calle>"))
        assertEquals("CUELLAR", Catastro.plain("Cuéllar"))
        assertTrue(Catastro.isRc("1234567 AB1234C"))
        assertFalse(Catastro.isRc("Calle Real"))
    }

    @Test fun filtrosDeAlrededores() {
        val l = Json.decodeFromString(Listing.serializer(),
            """{"id":"a:1","src":"a","srcName":"A","url":"u","near":{"super":[0.4,"Súper"],"colegio":[3.0,""]},"drive":{"ave":12}}""")
        assertTrue(l.matches(Filters(maxDrive = mapOf("ave" to 15), services = setOf("super"))))
        assertFalse(l.matches(Filters(maxDrive = mapOf("ave" to 10))))
        assertFalse(l.matches(Filters(maxDrive = mapOf("madrid" to 90))))
        assertFalse(l.matches(Filters(services = setOf("colegio"))))
    }
}
