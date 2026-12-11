package com.agent.acornatlas.support.shop;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.agent.acornatlas.support.shop.entity.Customer;

@Repository
public class CustomerRepository {

    private final JdbcClient jdbc;

    public CustomerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * All customers in seed order (Maya, the main demo customer, comes first).
     */
    public List<Customer> findAll() {
        return jdbc.sql("""
                SELECT id, name, email FROM customer
                ORDER BY CASE id WHEN 'maya' THEN 0 ELSE 1 END, name
                """)
            .query(Customer.class)
            .list();
    }

    public boolean exists(String id) {
        return jdbc.sql("SELECT COUNT(*) FROM customer WHERE id = :id")
            .param("id", id)
            .query(Integer.class)
            .single() > 0;
    }

}
