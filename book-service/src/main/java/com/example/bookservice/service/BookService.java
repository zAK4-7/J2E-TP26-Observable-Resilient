package com.example.bookservice.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.example.bookservice.domain.Book;
import com.example.bookservice.repo.BookRepository;

import jakarta.transaction.Transactional;

@Service
public class BookService {

    private final BookRepository repo;
    private final PricingClient pricing;

    public BookService(BookRepository repo, PricingClient pricing) {
        this.repo = repo;
        this.pricing = pricing;
    }

    public List<Book> all() {
        return repo.findAll();
    }

    public Book create(Book book) {
        repo.findByTitle(book.getTitle()).ifPresent(existing -> {
            throw new IllegalArgumentException("Title already exists");
        });
        return repo.save(book);
    }

    /**
     * Decrements the stock and prices the loan atomically. The pessimistic lock
     * serializes concurrent borrows across the three instances.
     */
    @Transactional
    public BorrowResult borrow(long id) {
        Book book = repo.findByIdForUpdate(id)
                .orElseThrow(() -> new IllegalArgumentException("Book not found"));

        book.decrementStock();
        double price = pricing.getPrice(id);

        return new BorrowResult(book.getId(), book.getTitle(), book.getStock(), price);
    }

    public record BorrowResult(Long id, String title, int stockLeft, double price) {
    }
}