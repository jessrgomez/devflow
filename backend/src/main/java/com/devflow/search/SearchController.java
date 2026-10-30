package com.devflow.search;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/search?q=login&limit=5 (signed in): up to `limit` results per category (searchService.js). */
@RestController
public class SearchController {

    private final SearchService search;

    public SearchController(SearchService search) {
        this.search = search;
    }

    @GetMapping("/api/search")
    public SearchService.SearchResponse search(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "" + SearchService.LIMIT_DEFAULT) int limit) {
        return search.search(q, limit);
    }
}
