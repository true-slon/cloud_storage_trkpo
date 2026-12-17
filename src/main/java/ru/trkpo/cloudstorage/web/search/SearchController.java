package ru.trkpo.cloudstorage.web.search;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.filesystem.FileCategory;
import ru.trkpo.cloudstorage.application.search.SearchResultResponse;
import ru.trkpo.cloudstorage.application.search.SearchService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/search")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping
    public List<SearchResultResponse> search(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) FileCategory category,
            @RequestParam(required = false) UUID folderId,
            HttpServletRequest request
    ) {
        UUID userId = (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
        return searchService.search(userId, q, category, folderId);
    }
}
