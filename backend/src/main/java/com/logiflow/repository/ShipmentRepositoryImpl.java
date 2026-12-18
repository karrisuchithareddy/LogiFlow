package com.logiflow.repository;

import com.logiflow.dto.ShipmentFilterCriteria;
import com.logiflow.dto.ShipmentResponse;
import com.logiflow.entity.Shipment;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Repository
public class ShipmentRepositoryImpl implements ShipmentRepositoryCustom {

    private static final char LIKE_ESCAPE_CHAR = '!';

    private final EntityManager entityManager;

    public ShipmentRepositoryImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public List<ShipmentResponse> findFilteredShipmentsByPartner(Long partnerId, ShipmentFilterCriteria criteria) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<ShipmentResponse> query = cb.createQuery(ShipmentResponse.class);
        Root<Shipment> root = query.from(Shipment.class);

        query.select(cb.construct(
            ShipmentResponse.class,
            root.get("id"),
            root.get("partner").get("id"),
            root.get("uploadJob").get("id"),
            root.get("shipmentId"),
            root.get("origin"),
            root.get("destination"),
            root.get("weight"),
            root.get("shipmentDate"),
            root.get("status"),
            root.get("createdAt"),
            root.get("updatedAt")
        ));

        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("partner").get("id"), partnerId));

        if (criteria != null) {
            if (criteria.shipmentId() != null) {
                predicates.add(containsIgnoreCase(cb, root.get("shipmentId"), criteria.shipmentId()));
            }
            if (criteria.status() != null) {
                predicates.add(cb.equal(root.get("status"), criteria.status()));
            }
            if (criteria.origin() != null) {
                predicates.add(containsIgnoreCase(cb, root.get("origin"), criteria.origin()));
            }
            if (criteria.destination() != null) {
                predicates.add(containsIgnoreCase(cb, root.get("destination"), criteria.destination()));
            }
            if (criteria.dateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("shipmentDate"), criteria.dateFrom()));
            }
            if (criteria.dateTo() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("shipmentDate"), criteria.dateTo()));
            }
        }

        query.where(predicates.toArray(Predicate[]::new));
        query.orderBy(cb.desc(root.get("createdAt")), cb.desc(root.get("id")));

        return entityManager.createQuery(query).getResultList();
    }

    private Predicate containsIgnoreCase(
        CriteriaBuilder cb,
        jakarta.persistence.criteria.Expression<String> expression,
        String term
    ) {
        String pattern = "%" + escapeLikeTerm(term.toLowerCase(Locale.ROOT)) + "%";
        return cb.like(cb.lower(expression), pattern, LIKE_ESCAPE_CHAR);
    }

    private String escapeLikeTerm(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == LIKE_ESCAPE_CHAR || ch == '%' || ch == '_') {
                escaped.append(LIKE_ESCAPE_CHAR);
            }
            escaped.append(ch);
        }
        return escaped.toString();
    }
}
