package com.factoryaudit.ui.navigation

object NavRoutes {
    const val CLIENT_LIST = "ClientList"
    const val CLIENT_DETAIL = "ClientDetail/{id}"
    const val CLIENT_FORM = "ClientForm?id={id}"
    const val AUDIT_LOG = "AuditLog"
    const val ADMIN_LOGIN = "AdminLogin"
    const val CHANGE_PIN = "ChangePin"

    fun clientDetail(id: String): String = "ClientDetail/$id"
    fun clientForm(id: String? = null): String =
        if (id == null) "ClientForm" else "ClientForm?id=$id"
}
