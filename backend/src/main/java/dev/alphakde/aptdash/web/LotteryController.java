package dev.alphakde.aptdash.web;

import dev.alphakde.aptdash.domain.SearchSettingsRepository;
import dev.alphakde.aptdash.service.LotteryService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/lotteries")
public class LotteryController {
    public record LotteryResponse(Double amiPercent, String yourBand, List<LotteryService.Lottery> lotteries) {}

    private final LotteryService service;
    private final SearchSettingsRepository settings;
    private List<Map<String, Object>> cached;
    private Instant cachedAt = Instant.EPOCH;

    public LotteryController(LotteryService service, SearchSettingsRepository settings) {
        this.service = service;
        this.settings = settings;
    }

    @GetMapping
    public synchronized LotteryResponse list(@RequestParam(defaultValue = "false") boolean refresh) {
        if (refresh || cached == null || Duration.between(cachedAt, Instant.now()).toMinutes() > 30) {
            cached = service.fetchOpen(LocalDate.now());
            cachedAt = Instant.now();
        }
        var s = settings.current();
        Integer income = s.annualIncome;
        return new LotteryResponse(
                income == null ? null : Math.round(LotteryService.amiPercent(income, s.householdSize) * 10) / 10.0,
                income == null ? null : LotteryService.amiCategory(income, s.householdSize),
                LotteryService.annotate(cached, income, s.householdSize, s.boroughList()));
    }
}
