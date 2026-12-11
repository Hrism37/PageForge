package com.pageforge.pdf.core

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy

object SecurityEngine {

    fun isEncrypted(doc: PDDocument): Boolean = doc.isEncrypted

    fun encrypt(doc: PDDocument, options: SecurityOptions) {
        val user = options.userPassword
        val owner = options.ownerPassword.ifBlank { options.userPassword }
        if (user.isBlank() && owner.isBlank()) return
        val permission = AccessPermission()
        permission.setCanPrint(options.allowPrint)
        permission.setCanExtractContent(options.allowCopy)
        permission.setCanModify(options.allowModify)
        permission.setCanModifyAnnotations(options.allowAnnotate)
        permission.setCanFillInForm(options.allowForms)
        val policy = StandardProtectionPolicy(owner, user, permission)
        policy.encryptionKeyLength = 128
        doc.protect(policy)
    }

    fun removeEncryption(doc: PDDocument) {
        if (!doc.isEncrypted) return
        doc.isAllSecurityToBeRemoved = true
    }

    /** Returns true when [password] opens the document; the caller still has to load it again. */
    fun verifyPassword(file: java.io.File, password: String): Boolean = try {
        PDDocument.load(file, password).use { true }
    } catch (e: Exception) {
        false
    }
}
