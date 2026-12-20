package com.appscrip.ops.service;

import com.appscrip.ops.domain.model.NotificationOutbox;

public interface NotificationClient {
    void send(NotificationOutbox notification) throws Exception;
    boolean isOutageSimulated();
    void setOutageSimulated(boolean simulated);
}
