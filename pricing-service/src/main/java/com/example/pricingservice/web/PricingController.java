package com.example.pricingservice.web;

import java.util.concurrent.ThreadLocalRandom;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Price endpoint. Two ways of failing are exposed so the caller's resilience
 * can be observed: a forced failure (?fail=true) and a random 30% failure.
 */
@RestController
@RequestMapping("/api/prices")
public class PricingController {

    @GetMapping("/{bookId}")
    public double price(@PathVariable long bookId,
                        @RequestParam(name = "fail", defaultValue = "false") boolean fail) {

        if (fail) {
            throw new IllegalStateException("Pricing down (forced)");
        }

        if (ThreadLocalRandom.current().nextInt(100) < 30) {
            throw new IllegalStateException("Random failure");
        }

        return 50.0 + (bookId % 10) * 5.0;
    }
}