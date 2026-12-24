package com.example.bookservice;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.example.bookservice.domain.Book;
import com.example.bookservice.repo.BookRepository;
import com.example.bookservice.service.BookService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Business tests on H2. The pricing call always fails here (base-url points to
 * a closed port) which also proves the resilience fallback returns 0.0.
 */
@SpringBootTest
@ActiveProfiles("test")
class BookServiceTest {

    @Autowired
    private BookService service;

    @Autowired
    private BookRepository repo;

    @BeforeEach
    void clean() {
        repo.deleteAll();
    }

    @Test
    void createRejectsDuplicateTitle() {
        service.create(new Book("Dune", "Herbert", 3));
        assertThrows(IllegalArgumentException.class,
                () -> service.create(new Book("Dune", "Herbert", 1)));
    }

    @Test
    void borrowDecrementsStock() {
        Book book = service.create(new Book("Dune", "Herbert", 3));

        BookService.BorrowResult result = service.borrow(book.getId());

        assertEquals(2, result.stockLeft());
        assertEquals(2, repo.findById(book.getId()).orElseThrow().getStock());
    }

    @Test
    void borrowWithoutStockThrows() {
        Book book = service.create(new Book("Dune", "Herbert", 0));
        assertThrows(IllegalStateException.class, () -> service.borrow(book.getId()));
    }

    @Test
    void unknownBookThrows() {
        assertThrows(IllegalArgumentException.class, () -> service.borrow(999L));
    }

    @Test
    void fallbackReturnsZeroWhenPricingIsDown() {
        Book book = service.create(new Book("Dune", "Herbert", 3));
        // pricing.base-url points to a closed port in the test profile
        assertEquals(0.0, service.borrow(book.getId()).price());
    }

    /**
     * Ten concurrent borrows on a stock of 4: exactly 4 must succeed, the others
     * must be rejected. Without the pessimistic lock this count would be wrong.
     */
    @Test
    void concurrentBorrowsNeverOversell() throws Exception {
        Book book = service.create(new Book("Dune", "Herbert", 4));
        Long id = book.getId();

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                start.await();
                try {
                    service.borrow(id);
                    success.incrementAndGet();
                } catch (IllegalStateException | IllegalArgumentException ex) {
                    conflict.incrementAndGet();
                }
                return null;
            });
        }

        List<Future<Void>> futures = new ArrayList<>();
        for (Callable<Void> task : tasks) {
            futures.add(pool.submit(task));
        }
        start.countDown();
        for (Future<Void> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertEquals(4, success.get(), "exactly the available stock must be borrowed");
        assertEquals(6, conflict.get(), "every extra borrow must be rejected");
        assertEquals(0, repo.findById(id).orElseThrow().getStock());
        assertTrue(conflict.get() > 0);
    }
}