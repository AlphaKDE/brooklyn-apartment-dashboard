package dev.alphakde.aptdash.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.domain.RoommateRepository;
import dev.alphakde.aptdash.service.GeocodeService;
import dev.alphakde.aptdash.service.LotteryService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClientException;

@SpringBootTest
@AutoConfigureMockMvc
class ApiTest {
    @Autowired MockMvc mvc;
    @Autowired ListingRepository listings;
    @Autowired RoommateRepository roommates;
    @Autowired dev.alphakde.aptdash.domain.WatchedBuildingRepository watched;
    @MockitoBean GeocodeService geocoder;
    @MockitoBean LotteryService lotteries;
    @MockitoBean dev.alphakde.aptdash.service.BuildingCheckService buildingChecks; // no city API calls from tests

    @BeforeEach
    void setUp() {
        listings.deleteAll();
        roommates.deleteAll();
        watched.deleteAll();
        when(geocoder.geocode(anyString()))
                .thenReturn(new GeocodeService.Place(40.6745, -73.9560, "Brooklyn", "Crown Heights", null));
    }

    @Test
    void addScoreAndUpdateListing() throws Exception {
        mvc.perform(post("/api/listings").contentType(MediaType.APPLICATION_JSON).content("""
                {"address":"1000 Bergen Street #4B","price":5200,"beds":2,
                 "description":"No fee, washer/dryer in unit, gym"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(1));

        mvc.perform(get("/api/listings"))
                .andExpect(jsonPath("$[0].passes").value(true))
                .andExpect(jsonPath("$[0].share").value(2600.0))
                .andExpect(jsonPath("$[0].listing.neighborhood").value("Crown Heights"))
                .andExpect(jsonPath("$[0].tier").exists());

        long id = listings.findAll().getFirst().id;
        mvc.perform(patch("/api/listings/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"touring\",\"washerDryer\":\"no\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("touring"));
        mvc.perform(get("/api/listings"))
                .andExpect(jsonPath("$[0].passes").value(false))
                .andExpect(jsonPath("$[0].reasons[0]").value("no in-unit washer/dryer"));
        mvc.perform(patch("/api/listings/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"bogus\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void starringAListingWatchesItsBuilding() throws Exception {
        for (String a : new String[] {"1000 Bergen Street #4B", "1000 Bergen St APT 2A", "12 Pacific St #1"}) {
            mvc.perform(post("/api/listings").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"address\":\"" + a + "\",\"price\":4000,\"beds\":1}")).andExpect(status().isOk());
        }
        long id = listings.findAll().stream().filter(l -> l.address.contains("4B")).findFirst().orElseThrow().id;

        String body = mvc.perform(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":" + id + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.address").value("1000 Bergen Street"))
                .andReturn().getResponse().getContentAsString();
        long watchId = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.id")).longValue();
        // starring again (or another unit in the building) keeps one entry
        mvc.perform(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON).content("{\"listingId\":" + id + "}"))
                .andExpect(jsonPath("$.id").value(watchId));

        mvc.perform(get("/api/watchlist"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].units.length()").value(2))
                .andExpect(jsonPath("$[0].onMarket").value(2));
        mvc.perform(get("/api/listings"))
                .andExpect(jsonPath("$[?(@.listing.address == '1000 Bergen St APT 2A')].watchId").value(org.hamcrest.Matchers.contains((int) watchId)))
                .andExpect(jsonPath("$[?(@.listing.address == '12 Pacific St #1')].watchId").value(org.hamcrest.Matchers.contains((Object) null)));

        mvc.perform(patch("/api/watchlist/" + watchId).contentType(MediaType.APPLICATION_JSON).content("{\"notes\":\"great light\"}"))
                .andExpect(jsonPath("$.notes").value("great light"));
        mvc.perform(delete("/api/watchlist/" + watchId)).andExpect(status().isNoContent());
        mvc.perform(get("/api/watchlist")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON).content("{\"listingId\":999999}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidListing() throws Exception {
        mvc.perform(post("/api/listings").contentType(MediaType.APPLICATION_JSON).content("{\"address\":\"\",\"price\":0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void importsEmlUpload() throws Exception {
        var eml = new MockMultipartFile("files", "alert.eml", "message/rfc822",
                getClass().getResourceAsStream("/fixtures/streeteasy_alert.eml"));
        mvc.perform(multipart("/api/import/eml").file(eml))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(3))
                .andExpect(jsonPath("$.added").value(3));
    }

    @Test
    void settingsRoundTrip() throws Exception {
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxShare\":2900,\"boroughs\":\"Brooklyn,Manhattan\",\"annualIncome\":100000}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/settings"))
                .andExpect(jsonPath("$.maxShare").value(2900))
                .andExpect(jsonPath("$.annualIncome").value(100000));
    }

    @Test
    void lotteriesAnnotatedWithIncomeBand() throws Exception {
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"annualIncome\":135000,\"boroughs\":\"Brooklyn\"}"));
        when(lotteries.fetchOpen(any())).thenReturn(List.of(
                java.util.Map.of("lottery_id", "7", "borough", "Brooklyn", "lottery_end_date", "2027-01-10",
                        "applied_income_ami_moderate", "4")));
        mvc.perform(get("/api/lotteries?refresh=true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.yourBand").value("moderate"))
                .andExpect(jsonPath("$.lotteries[0].eligible").value(true));
    }

    @Test
    void upstreamFailureIs502() throws Exception {
        when(lotteries.fetchOpen(any())).thenThrow(new RestClientException("data.cityofnewyork.us down"));
        mvc.perform(get("/api/lotteries?refresh=true"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value("data.cityofnewyork.us down"));
    }

    @Test
    void roommateCrud() throws Exception {
        mvc.perform(post("/api/roommates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sam\",\"budget\":2600}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("lead"));
        mvc.perform(get("/api/roommates")).andExpect(jsonPath("$[0].name").value("Sam"));
        mvc.perform(post("/api/roommates").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void gmailNotConfiguredIs400() throws Exception {
        mvc.perform(post("/api/import/gmail?since=2026-12-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/import/status")).andExpect(jsonPath("$.gmailConfigured").value(false));
    }
}
