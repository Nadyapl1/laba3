
package com.example.laba1.service;

import com.example.laba1.model.CommercialOffer;
import com.example.laba1.model.PurchaseOrder;
import com.example.laba1.repository.CommercialOfferRepository;
import com.example.laba1.repository.PurchaseRequestRepository;
import com.example.laba1.repository.SupplierRepository;
import com.example.laba1.repository.PurchaseOrderRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.NoSuchElementException;

@Service
public class CommercialOfferService {

    private final CommercialOfferRepository repository;
    private final PurchaseRequestRepository requestRepository;
    private final SupplierRepository supplierRepository;
    private final PurchaseOrderRepository orderRepository;

    public CommercialOfferService(
            CommercialOfferRepository repository,
            PurchaseRequestRepository requestRepository,
            SupplierRepository supplierRepository,
            PurchaseOrderRepository orderRepository) {
        this.repository = repository;
        this.requestRepository = requestRepository;
        this.supplierRepository = supplierRepository;
        this.orderRepository = orderRepository;
    }

    public List<CommercialOffer> findAll() {
        return repository.findAll();
    }

    public CommercialOffer findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException(
                        "Коммерческое предложение не найдено: " + id));
    }

    public CommercialOffer create(CommercialOffer offer) {
        validateReferences(offer);
        validateOfferValues(offer);

        offer.setId(null);

        return repository.save(offer);
    }

    public CommercialOffer update(Long id, CommercialOffer changes) {
        CommercialOffer offer = findById(id);

        if (changes.getPurchaseRequestId() != null) {
            offer.setPurchaseRequestId(changes.getPurchaseRequestId());
        }

        if (changes.getSupplierId() != null) {
            offer.setSupplierId(changes.getSupplierId());
        }

        if (changes.getPrice() != null) {
            offer.setPrice(changes.getPrice());
        }

        if (changes.getDeliveryDays() != null) {
            offer.setDeliveryDays(changes.getDeliveryDays());
        }

        if (changes.getValidUntil() != null) {
            offer.setValidUntil(changes.getValidUntil());
        }

        validateReferences(offer);
        validateOfferValues(offer);

        return repository.save(offer);
    }

    private void validateOfferValues(CommercialOffer offer) {
        if (offer.getPrice() == null
                || offer.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Цена предложения должна быть больше нуля");
        }

        if (offer.getDeliveryDays() == null
                || offer.getDeliveryDays() <= 0) {
            throw new IllegalArgumentException(
                    "Срок поставки должен быть больше нуля дней");
        }

        if (offer.getValidUntil() == null) {
            throw new IllegalArgumentException(
                    "Срок действия предложения обязателен");
        }
    }

    private void validateReferences(CommercialOffer offer) {
        if (offer.getPurchaseRequestId() == null
                || !requestRepository.existsById(
                        offer.getPurchaseRequestId())) {
            throw new NoSuchElementException("Заявка не найдена");
        }

        if (offer.getSupplierId() == null
                || !supplierRepository.existsById(
                        offer.getSupplierId())) {
            throw new NoSuchElementException("Поставщик не найден");
        }
    }

    public void delete(Long id) {
        findById(id);

        List<Long> orderIds = orderRepository.findAll().stream()
                .filter(order ->
                        id.equals(order.getCommercialOfferId()))
                .map(PurchaseOrder::getId)
                .toList();

        orderIds.forEach(orderRepository::deleteById);

        repository.deleteById(id);
    }
}
