package com.example.laba1.service;

import com.example.laba1.model.PurchaseOrder;
import com.example.laba1.model.PurchaseRequest;
import com.example.laba1.model.CommercialOffer;
import com.example.laba1.model.Supplier;
import com.example.laba1.repository.PurchaseOrderRepository;
import com.example.laba1.repository.PurchaseRequestRepository;
import com.example.laba1.repository.CommercialOfferRepository;
import com.example.laba1.repository.SupplierRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;

@Service
public class PurchaseOrderService {

    private final PurchaseOrderRepository repository;
    private final PurchaseRequestRepository requestRepository;
    private final CommercialOfferRepository offerRepository;
    private final SupplierRepository supplierRepository;

    public PurchaseOrderService(
            PurchaseOrderRepository repository,
            PurchaseRequestRepository requestRepository,
            CommercialOfferRepository offerRepository,
            SupplierRepository supplierRepository) {
        this.repository = repository;
        this.requestRepository = requestRepository;
        this.offerRepository = offerRepository;
        this.supplierRepository = supplierRepository;
    }

    public List<PurchaseOrder> findAll() {
        return repository.findAll();
    }

    public PurchaseOrder findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException(
                        "Закупочный заказ не найден: " + id));
    }

    public PurchaseOrder create(PurchaseOrder order) {
        validateReferences(order);
        order.setId(null);
        order.setConfirmedAt(null);
        order.setDeliveredAt(null);
        order.setCancelledAt(null);

        if (order.getStatus() == null || order.getStatus().isBlank()) {
            order.setStatus("CREATED");
        }

        return repository.save(order);
    }

    public PurchaseOrder update(Long id, PurchaseOrder changes) {
        PurchaseOrder order = findById(id);

        if (changes.getPurchaseRequestId() != null) {
            order.setPurchaseRequestId(changes.getPurchaseRequestId());
        }
        if (changes.getCommercialOfferId() != null) {
            order.setCommercialOfferId(changes.getCommercialOfferId());
        }
        if (changes.getStatus() != null) {
            order.setStatus(changes.getStatus());
        }

        validateReferences(order);
        return repository.save(order);
    }

    private void validateReferences(PurchaseOrder order) {
        if (order.getPurchaseRequestId() == null
                || !requestRepository.existsById(
                        order.getPurchaseRequestId())) {
            throw new IllegalArgumentException("Заявка не найдена");
        }

        CommercialOffer offer = offerRepository
                .findById(order.getCommercialOfferId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Коммерческое предложение не найдено"));

        if (!offer.getPurchaseRequestId()
                .equals(order.getPurchaseRequestId())) {
            throw new IllegalArgumentException(
                    "Предложение не относится к указанной заявке");
        }
    }

    @Transactional
    public PurchaseOrder confirm(Long id) {
        PurchaseOrder order = findById(id);

        if (!"CREATED".equalsIgnoreCase(order.getStatus())) {
            throw new IllegalStateException(
                    "Подтвердить можно только заказ в статусе CREATED");
        }

        PurchaseRequest request = getRequest(order.getPurchaseRequestId());

        if (!"ACCEPTED".equalsIgnoreCase(request.getStatus())) {
            throw new IllegalStateException(
                    "Заявка по заказу должна быть в статусе ACCEPTED");
        }

        order.setStatus("CONFIRMED");
        order.setConfirmedAt(LocalDateTime.now());
        request.setStatus("IN_PROGRESS");

        PurchaseOrder savedOrder = repository.save(order);
        requestRepository.save(request);

        return savedOrder;
    }

    @Transactional
    public PurchaseOrder receive(Long id) {
        PurchaseOrder order = findById(id);

        if (!"CONFIRMED".equalsIgnoreCase(order.getStatus())) {
            throw new IllegalStateException(
                    "Получить можно только подтверждённый заказ");
        }

        PurchaseRequest request = getRequest(order.getPurchaseRequestId());

        if (!"IN_PROGRESS".equalsIgnoreCase(request.getStatus())) {
            throw new IllegalStateException(
                    "Заявка по заказу должна быть в статусе IN_PROGRESS");
        }

        order.setStatus("DELIVERED");
        order.setDeliveredAt(LocalDateTime.now());
        request.setStatus("COMPLETED");

        PurchaseOrder savedOrder = repository.save(order);
        requestRepository.save(request);

        return savedOrder;
    }

    @Transactional
    public PurchaseOrder cancel(Long id) {
        PurchaseOrder order = findById(id);

        boolean cancellable =
                "CREATED".equalsIgnoreCase(order.getStatus())
                        || "CONFIRMED".equalsIgnoreCase(order.getStatus());

        if (!cancellable) {
            throw new IllegalStateException(
                    "Отменить можно только заказ в статусе CREATED или CONFIRMED");
        }

        PurchaseRequest request = getRequest(order.getPurchaseRequestId());

        boolean requestInProgress =
                "ACCEPTED".equalsIgnoreCase(request.getStatus())
                        || "IN_PROGRESS".equalsIgnoreCase(request.getStatus());

        if (!requestInProgress) {
            throw new IllegalStateException(
                    "Нельзя отменить заказ для заявки в этом статусе");
        }

        order.setStatus("CANCELLED");
        order.setCancelledAt(LocalDateTime.now());
        request.setStatus("OPEN");

        PurchaseOrder savedOrder = repository.save(order);
        requestRepository.save(request);

        return savedOrder;
    }

    @Transactional
    public PurchaseOrder selectBestOffer(Long requestId) {
        PurchaseRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new NoSuchElementException(
                        "Заявка не найдена: " + requestId));

        if (!"PENDING_APPROVAL".equalsIgnoreCase(request.getStatus())) {
            throw new IllegalStateException(
                    "Автоматический выбор возможен только для заявки "
                            + "в статусе PENDING_APPROVAL");
        }

        if (hasActiveOrder(requestId)) {
            throw new IllegalStateException(
                    "Для этой заявки уже существует активный заказ");
        }

        LocalDateTime now = LocalDateTime.now();

        List<CommercialOffer> eligibleOffers = offerRepository.findAll()
                .stream()
                .filter(offer -> requestId.equals(
                        offer.getPurchaseRequestId()))
                .filter(offer -> offer.getValidUntil() != null
                        && offer.getValidUntil().isAfter(now))
                .filter(offer -> offer.getPrice() != null
                        && offer.getPrice().signum() > 0
                        && offer.getDeliveryDays() != null
                        && offer.getDeliveryDays() > 0)
                .filter(offer -> request.getMaxAmount() != null
                        && offer.getPrice().compareTo(
                                request.getMaxAmount()) <= 0)
                .filter(offer -> supplierRepository
                        .findById(offer.getSupplierId())
                        .map(supplier -> Boolean.TRUE.equals(
                                supplier.getApproved()))
                        .orElse(false))
                .sorted(Comparator
                        .comparing(CommercialOffer::getPrice)
                        .thenComparing(CommercialOffer::getDeliveryDays)
                        .thenComparing(CommercialOffer::getId))
                .toList();

        if (eligibleOffers.isEmpty()) {
            throw new IllegalStateException(
                    "Нет допустимых коммерческих предложений: "
                            + "проверьте срок действия, цену и допуск поставщика");
        }

        return createOrderFromOffer(request, eligibleOffers.get(0));
    }

    @Transactional
    public PurchaseOrder acceptOffer(Long offerId) {
        // 1. Находим коммерческое предложение.
        CommercialOffer offer = offerRepository.findById(offerId)
                .orElseThrow(() -> new NoSuchElementException(
                        "Коммерческое предложение не найдено: " + offerId));

        // 2. Проверяем срок действия.
        if (offer.getValidUntil() == null
                || !offer.getValidUntil().isAfter(LocalDateTime.now())) {
            throw new IllegalStateException(
                    "Срок действия коммерческого предложения истёк");
        }

        // 3. Находим заявку, к которой относится предложение.
        PurchaseRequest request = getRequest(offer.getPurchaseRequestId());

        // 4. Принимать можно только заявку, отправленную на согласование.
        if (!"PENDING_APPROVAL".equalsIgnoreCase(request.getStatus())) {
            throw new IllegalStateException(
                    "Заявка не отправлена на согласование");
        }

        // 5. Проверяем цену, срок поставки и бюджет.
        if (offer.getPrice() == null
                || offer.getPrice().signum() <= 0) {
            throw new IllegalStateException(
                    "Цена предложения должна быть больше нуля");
        }

        if (offer.getDeliveryDays() == null
                || offer.getDeliveryDays() <= 0) {
            throw new IllegalStateException(
                    "Срок поставки должен быть больше нуля дней");
        }

        if (request.getMaxAmount() == null
                || offer.getPrice().compareTo(request.getMaxAmount()) > 0) {
            throw new IllegalStateException(
                    "Цена предложения превышает бюджет заявки");
        }

        // 6. Проверяем, что поставщик существует и одобрен.
        Supplier supplier = supplierRepository
                .findById(offer.getSupplierId())
                .orElseThrow(() -> new NoSuchElementException(
                        "Поставщик не найден"));

        if (!Boolean.TRUE.equals(supplier.getApproved())) {
            throw new IllegalStateException(
                    "Поставщик не одобрен");
        }

        // 7. Не допускаем второго активного заказа для заявки.
        if (hasActiveOrder(request.getId())) {
            throw new IllegalStateException(
                    "Для этой заявки уже существует заказ");
        }

        // 8. Создаём заказ и переводим заявку в ACCEPTED.
        return createOrderFromOffer(request, offer);
    }

    private PurchaseRequest getRequest(Long requestId) {
        return requestRepository.findById(requestId)
                .orElseThrow(() -> new NoSuchElementException(
                        "Заявка не найдена"));
    }

    private boolean hasActiveOrder(Long requestId) {
        return repository.findAll().stream()
                .anyMatch(order -> requestId.equals(
                        order.getPurchaseRequestId())
                        && !"CANCELLED".equalsIgnoreCase(order.getStatus()));
    }

    private PurchaseOrder createOrderFromOffer(
            PurchaseRequest request,
            CommercialOffer offer) {
        PurchaseOrder order = new PurchaseOrder();
        order.setPurchaseRequestId(request.getId());
        order.setCommercialOfferId(offer.getId());
        order.setStatus("CREATED");

        PurchaseOrder savedOrder = repository.save(order);

        request.setStatus("ACCEPTED");
        requestRepository.save(request);

        return savedOrder;
    }

    public void delete(Long id) {
        findById(id);
        repository.deleteById(id);
    }
}
