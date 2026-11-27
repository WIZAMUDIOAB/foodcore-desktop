module com.foodcore {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.sql;
    requires java.desktop;
    requires java.logging;
    requires com.zaxxer.hikari;
    requires org.flywaydb.core;

    opens com.foodcore to javafx.fxml;
    opens com.foodcore.controller to javafx.fxml;
    exports com.foodcore;
    exports com.foodcore.controller;
    exports com.foodcore.model;
    exports com.foodcore.service;
    exports com.foodcore.service.impl;
    exports com.foodcore.dao;
    exports com.foodcore.dao.impl;
    exports com.foodcore.events;
    exports com.foodcore.security;
    exports com.foodcore.tx;
    exports com.foodcore.tx.impl;

    uses com.foodcore.dao.AuditoriaDAO;
    uses com.foodcore.dao.ConfiguracionImpresoraDAO;
    uses com.foodcore.dao.RolDAO;
    uses com.foodcore.dao.TerminalDAO;
    uses com.foodcore.dao.TokenBlacklistDAO;
    uses com.foodcore.dao.UsuarioDAO;
    uses com.foodcore.events.OutboxRepository;
    uses com.foodcore.tx.TransactionManager;

    provides com.foodcore.dao.AuditoriaDAO with com.foodcore.dao.impl.AuditoriaDAOImpl;
    provides com.foodcore.dao.ConfiguracionImpresoraDAO with com.foodcore.dao.impl.ConfiguracionImpresoraDAOImpl;
    provides com.foodcore.dao.RolDAO with com.foodcore.dao.impl.RolDAOImpl;
    provides com.foodcore.dao.TerminalDAO with com.foodcore.dao.impl.TerminalDAOImpl;
    provides com.foodcore.dao.TokenBlacklistDAO with com.foodcore.dao.impl.TokenBlacklistDAOImpl;
    provides com.foodcore.dao.UsuarioDAO with com.foodcore.dao.impl.UsuarioDAOImpl;
    provides com.foodcore.events.OutboxRepository with com.foodcore.dao.impl.JdbcOutboxRepository;
    provides com.foodcore.tx.TransactionManager with com.foodcore.tx.impl.JdbcTransactionManager;
}
