package com.venueflow.event.infrastructure.controller;

import com.venueflow.event.application.EventQueryService;
import com.venueflow.event.application.EventService;
import com.venueflow.event.application.criteria.EventCriteria;
import com.venueflow.event.application.dto.CreateEventDto;
import com.venueflow.event.application.dto.EventDto;
import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.shared.api.PageResponseDto;
import com.venueflow.shared.error.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/events")
public class EventController {

    private final EventService eventService;
    private final EventQueryService eventQueryService;

    public EventController(EventService eventService, EventQueryService eventQueryService) {
        this.eventService = eventService;
        this.eventQueryService = eventQueryService;
    }

    @PostMapping
    public ResponseEntity<EventDto> create(@Valid @RequestBody CreateEventDto request) {
        EventDto created = eventService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").build(created.id());
        return ResponseEntity.created(location).body(created);
    }

    @PostMapping("/{id}/publish")
    public EventDto publish(@PathVariable Long id) {
        return eventService.publish(id);
    }

    @GetMapping("/{id}")
    public EventDto getById(@PathVariable Long id) {
        return eventQueryService.getById(id);
    }

    /**
     * Timestamps must be ISO-8601 instants, e.g. {@code 2026-12-01T09:00:00Z}. A literal "+" in an
     * offset must be URL-encoded as %2B, so prefer "Z".
     */
    @GetMapping
    public PageResponseDto<EventDto> list(
            @RequestParam(required = false) EventStatus status,
            @RequestParam(required = false) Instant startsFrom,
            @RequestParam(required = false) Instant startsBefore,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            HttpServletRequest request) {
        EventCriteria criteria = new EventCriteria(status, startsFrom, startsBefore);
        PageRequest pageable = PageRequest.of(page, size, parseSort(request.getParameterValues("sort")));
        return PageResponseDto.from(eventQueryService.search(criteria, pageable));
    }

    /** Parses {@code sort=property[,asc|desc]} (repeatable). The property allowlist lives in the service. */
    private static Sort parseSort(String[] sortParams) {
        if (sortParams == null || sortParams.length == 0) {
            return Sort.unsorted();
        }
        List<Sort.Order> orders = new ArrayList<>();
        for (String param : sortParams) {
            String[] parts = param.split(",");
            if (parts.length > 2 || parts[0].isBlank()) {
                throw new InvalidRequestException("Invalid sort.", "sort", "Use sort=property[,asc|desc].");
            }
            String direction = parts.length == 2 ? parts[1].strip() : "asc";
            if (!direction.equalsIgnoreCase("asc") && !direction.equalsIgnoreCase("desc")) {
                throw new InvalidRequestException("Invalid sort.", "sort", "Direction must be asc or desc.");
            }
            orders.add(new Sort.Order(Sort.Direction.fromString(direction), parts[0].strip()));
        }
        return Sort.by(orders);
    }
}
