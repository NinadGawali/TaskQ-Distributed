package com.taskq.scheduler.repository;

import com.taskq.common.enums.JobStatus;
import com.taskq.scheduler.entity.Job;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Composable filters for the Jobs list endpoint.
 *
 * <p>Search runs in the database rather than over the current page. Filtering client-side (as
 * the dashboard did before this existed) silently misses every match that happens to sit on
 * another page — which looks identical to "no results" to the user.
 */
public final class JobSpecifications {

    private JobSpecifications() {
    }

    public static Specification<Job> matching(JobStatus status, String search) {
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (status != null) {
                predicates.add(builder.equal(root.get("status"), status));
            }

            if (search != null && !search.isBlank()) {
                // LIKE with escaped wildcards so a user typing '%' searches for a literal '%'
                // instead of matching everything.
                String pattern = "%" + escapeLikeWildcards(search.trim().toLowerCase(Locale.ROOT)) + "%";
                predicates.add(builder.or(
                        builder.like(builder.lower(root.get("name")), pattern, '\\'),
                        builder.like(builder.lower(root.get("description")), pattern, '\\'),
                        builder.like(builder.lower(root.get("dockerImage")), pattern, '\\')));
            }

            return predicates.isEmpty()
                    ? builder.conjunction()
                    : builder.and(predicates.toArray(new Predicate[0]));
        };
    }

    private static String escapeLikeWildcards(String input) {
        return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
