/*
 * Copyright 2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.schildbach.pte;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.json.JSONException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.sun.net.httpserver.HttpServer;

import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.dto.QueryDeparturesResult;
import de.schildbach.pte.exception.ParserException;
import okhttp3.HttpUrl;

public class HafasClientInterfaceTest {
    private HttpServer server;
    private AbstractHafasClientInterfaceProvider provider;

    @Before
    public void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final HttpUrl base = HttpUrl.parse("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        provider = new AbstractHafasClientInterfaceProvider(NetworkId.DB, base, new Product[] { Product.BUS }) {
        }.setApiVersion("1.18").setApiClient("{}");
        server.start();
    }

    @After
    public void tearDown() {
        server.stop(0);
    }

    private static final String STATIONS = "'icoL':[{}],'locL':[{'type':'S','name':'Station','extId':'1'}]";

    private void respond(final String method, final String result) {
        final String response = "{'ver':'1.18','svcResL':["
                + "{'meth':'ServerInfo','res':{'sD':'20240601','sT':'120000'}},"
                + "{'meth':'" + method + "','err':'OK','res':{" + result + "}}]}";
        final byte[] data = response.replace('\'', '"').getBytes(StandardCharsets.UTF_8);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
    }

    private QueryDeparturesResult departures(final String common, final int remarkIndex) throws Exception {
        respond("StationBoard", "'common':{" + common + STATIONS + "},"
                + "'jnyL':[{'date':'20240601','stbStop':{'locX':0,'dProdX':0,'dTimeS':'120500'},"
                + "'remL':[{'remX':" + remarkIndex + "}]}]");
        return provider.queryDepartures("1", new Date(), 10, true);
    }

    private static final String PRODUCT = "'prodL':[{'name':'Bus','cls':1,'icoX':0}],";
    private static final String REMARK = "'remL':[{'code':'l?','txtN':'Platform change'}],";

    @Test
    public void validRemark() throws Exception {
        final QueryDeparturesResult result = departures(PRODUCT + REMARK, 0);
        assertEquals("Platform change", result.stationDepartures.get(0).departures.get(0).message);
    }

    @Test
    public void missingRemarks() {
        assertTrue(assertThrows(ParserException.class, () -> departures(PRODUCT, 0)).getCause() instanceof JSONException);
    }

    @Test
    public void invalidRemarkIndex() {
        assertThrows(ParserException.class, () -> departures(PRODUCT + REMARK, 1));
    }

    @Test
    public void negativeRemarkIndex() {
        assertThrows(ParserException.class, () -> departures(PRODUCT + REMARK, -1));
    }

    @Test
    public void missingProducts() {
        assertThrows(ParserException.class, () -> departures(REMARK, 0));
    }

    @Test
    public void missingOperators() {
        final String product = "'prodL':[{'name':'Bus','cls':1,'icoX':0,'oprX':0}],";
        assertThrows(ParserException.class, () -> departures(product + REMARK, 0));
    }

    @Test
    public void invalidIconIndex() {
        final String product = "'prodL':[{'name':'Bus','cls':1,'icoX':1}],";
        assertThrows(ParserException.class, () -> departures(product + REMARK, 0));
    }

    private void assertInvalidTripReference(final String journey, final String listName) {
        respond("TripSearch", "'common':{" + PRODUCT + STATIONS + ",'polyL':[]},"
                + "'outConL':[{'dep':{'locX':0},'arr':{'locX':0},'date':'20240601',"
                + "'secL':[{'type':'JNY','dep':{'locX':0,'dTimeS':'120500'},"
                + "'arr':{'locX':0,'aTimeS':'121500'},'jny':{" + journey + "}}]}]");
        final Location from = new Location(LocationType.STATION, "1");
        final Location to = new Location(LocationType.STATION, "2");
        final ParserException error = assertThrows(ParserException.class,
                () -> provider.queryTrips(from, null, to, new Date(), true, null));
        assertTrue(error.getCause().getMessage().contains(listName));
    }

    @Test
    public void invalidTripProductIndex() {
        assertInvalidTripReference("'prodX':1", "prodL");
    }

    @Test
    public void missingTripRemarks() {
        assertInvalidTripReference("'prodX':0,'remL':[{'remX':0}]", "remL");
    }

    @Test
    public void missingCoordinateSystems() {
        assertInvalidTripReference("'prodX':0,'polyG':{'crdSysX':0,'polyXL':[]}", "crdSysL");
    }

    @Test
    public void invalidPolylineIndex() {
        assertInvalidTripReference("'prodX':0,'polyG':{'polyXL':[0]}", "polyL");
    }
}
