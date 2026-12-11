package com.pageforge.pdf.core

import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDNonTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField

object FormEngine {

    fun fields(doc: PDDocument): List<FormFieldInfo> {
        val form = doc.documentCatalog.acroForm ?: return emptyList()
        val out = ArrayList<FormFieldInfo>()
        for (field in form.fields) collect(field, doc, out)
        return out
    }

    private fun collect(field: PDField, doc: PDDocument, out: MutableList<FormFieldInfo>) {
        val children = try {
            (field as? PDNonTerminalField)?.children
        } catch (e: Exception) {
            null
        }
        if (!children.isNullOrEmpty()) {
            for (child in children) collect(child, doc, out)
            return
        }
        val type = typeOf(field)
        val widget = field.widgets.firstOrNull()
        val pageIndex = widget?.let { pageIndexOf(doc, it) } ?: -1
        val rect = widget?.let { toRectF(it.rectangle) } ?: RectF()
        var options: List<String> = emptyList()
        var multiline = false
        var checked = false
        val value = try {
            field.valueAsString ?: ""
        } catch (e: Exception) {
            ""
        }
        when (field) {
            is PDChoice -> {
                options = try {
                    field.options.toList()
                } catch (e: Exception) {
                    emptyList()
                }
                checked = value.isNotBlank()
            }
            is PDCheckBox -> checked = try {
                field.isChecked
            } catch (e: Exception) {
                false
            }
            is PDRadioButton -> {
                options = try {
                    field.exportValues.toList()
                } catch (e: Exception) {
                    emptyList()
                }
                checked = value.isNotBlank()
            }
            is PDTextField -> multiline = try {
                field.isMultiline
            } catch (e: Exception) {
                false
            }
        }
        val readOnly = try {
            field.isReadOnly
        } catch (e: Exception) {
            false
        }
        out.add(
            FormFieldInfo(
                name = field.fullyQualifiedName ?: field.partialName ?: "",
                type = type,
                value = value,
                options = options,
                checked = checked,
                readOnly = readOnly,
                pageIndex = pageIndex,
                rect = rect,
                multiline = multiline
            )
        )
    }

    private fun typeOf(field: PDField): FieldType = when (field) {
        is PDTextField -> FieldType.TEXT
        is PDCheckBox -> FieldType.CHECKBOX
        is PDRadioButton -> FieldType.RADIO
        is PDChoice -> FieldType.CHOICE
        is PDSignatureField -> FieldType.SIGNATURE
        else -> FieldType.UNKNOWN
    }

    private fun pageIndexOf(doc: PDDocument, widget: PDAnnotationWidget): Int {
        val page = try {
            widget.page
        } catch (e: Exception) {
            null
        }
        if (page != null) {
            val index = doc.pages.indexOf(page)
            if (index >= 0) return index
        }
        return -1
    }

    private fun toRectF(rect: com.tom_roush.pdfbox.pdmodel.common.PDRectangle?): RectF {
        if (rect == null) return RectF()
        return RectF(rect.lowerLeftX, rect.lowerLeftY, rect.upperRightX, rect.upperRightY)
    }

    fun flatten(doc: PDDocument) {
        val form = doc.documentCatalog.acroForm ?: return
        form.flatten()
    }

    fun setText(doc: PDDocument, name: String, value: String) {
        val form = doc.documentCatalog.acroForm ?: return
        val field = form.getField(name) ?: return
        (field as? PDTextField)?.setValue(value)
    }

    fun setChecked(doc: PDDocument, name: String, checked: Boolean) {
        val form = doc.documentCatalog.acroForm ?: return
        val field = form.getField(name) ?: return
        when (field) {
            is PDCheckBox -> if (checked) field.check() else field.unCheck()
            is PDRadioButton -> field.value = if (checked) name else "Off"
        }
    }

    fun setChoice(doc: PDDocument, name: String, value: String) {
        val form = doc.documentCatalog.acroForm ?: return
        val field = form.getField(name) ?: return
        (field as? PDChoice)?.setValue(value)
    }

    fun hasForm(doc: PDDocument): Boolean {
        val form: PDAcroForm = doc.documentCatalog.acroForm ?: return false
        return try {
            form.fields.isNotEmpty()
        } catch (e: Exception) {
            false
        }
    }
}
