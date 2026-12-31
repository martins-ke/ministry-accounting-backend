
package com.stackteck.ministry.report;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import com.stackteck.ministry.attachment.AttachmentService.AttachmentContent;
import com.stackteck.ministry.report.ReportDtos.EvidenceReference;
import com.stackteck.ministry.report.ReportDtos.ReportDetails;
import com.stackteck.ministry.report.ReportDtos.ReportSnapshot;
import com.stackteck.ministry.report.ReportDtos.ReportTransaction;
import com.stackteck.ministry.transaction.TransactionType;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.rendering.PDFRenderer;

import org.springframework.stereotype.Service;

@Service
public class ReportPdfService {

    private static final Color NAVY = new Color(23, 43, 77);
    private static final Color ORANGE = new Color(255, 96, 22);
    private static final Color MUTED = new Color(100, 112, 128);
    private static final Color LIGHT = new Color(238, 243, 247);
    private static final Color ALTERNATE_ROW = new Color(248, 250, 252);
    private static final Color BORDER = new Color(220, 226, 233);
    private static final Color PALE_ORANGE = new Color(255, 244, 236);

    private static final DateTimeFormatter REPORT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private static final Font TITLE =
            new Font(Font.HELVETICA, 18, Font.BOLD, NAVY);

    private static final Font MINISTRY =
            new Font(Font.HELVETICA, 13, Font.BOLD, ORANGE);

    private static final Font HEADING =
            new Font(Font.HELVETICA, 11, Font.BOLD, NAVY);

    private static final Font BODY =
            new Font(Font.HELVETICA, 9.5f, Font.NORMAL, NAVY);

    private static final Font CONTACT =
            new Font(Font.HELVETICA, 7.5f, Font.NORMAL, MUTED);

    private static final Font SMALL =
            new Font(Font.HELVETICA, 7.5f, Font.NORMAL, MUTED);

    private static final Font TABLE_HEADER =
            new Font(Font.HELVETICA, 8.5f, Font.BOLD, Color.WHITE);

    private static final Font TABLE_BODY =
            new Font(Font.HELVETICA, 9f, Font.NORMAL, NAVY);

    private static final Font RUNNING_BALANCE =
            new Font(Font.HELVETICA, 9f, Font.BOLD, NAVY);

    private static final Font META_FONT =
            new Font(Font.HELVETICA, 9.5f, Font.BOLD, NAVY);

    private static final Font RECIPIENT_FONT =
            new Font(Font.HELVETICA, 9.5f, Font.BOLD, NAVY);

    private static final Font SIGNOFF_LABEL =
            new Font(Font.HELVETICA, 8.5f, Font.BOLD, NAVY);

    private static final Font EVIDENCE_LABEL =
            new Font(Font.HELVETICA, 8.5f, Font.BOLD, NAVY);

    private static final Font EVIDENCE_NOTE =
            new Font(Font.HELVETICA, 8f, Font.NORMAL, MUTED);

    private static final float SMALL_IMAGE_WIDTH = 245f;
    private static final float SMALL_IMAGE_HEIGHT = 165f;

    private static final float LARGE_IMAGE_WIDTH = 500f;
    private static final float LARGE_IMAGE_HEIGHT = 300f;

    private static final float PDF_EVIDENCE_WIDTH = 500f;
    private static final float PDF_EVIDENCE_HEIGHT = 620f;

    private static final float SECTION_GAP = 10f;
    private static final float EVIDENCE_HEADING_TOP_SPACE = 36f;
    private static final float EVIDENCE_DESCRIPTION_GAP = 10f;
    private static final float EVIDENCE_GAP = 10f;

    private record EvidenceImage(String description, Image image) {}

    public byte[] generate(
            ReportSnapshot report,
            Map<Long, AttachmentContent> evidence
    ) throws IOException {

        byte[] reportBody = createReportBody(report, evidence);

        try (PDDocument document = Loader.loadPDF(reportBody);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            addContinuousPageNumbers(document);

            document.save(output);

            return output.toByteArray();
        }
    }

    private byte[] createReportBody(
            ReportSnapshot report,
            Map<Long, AttachmentContent> evidence
    ) throws IOException, DocumentException {

        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            Document document = new Document(
                    PageSize.A4,
                    42,
                    42,
                    36,
                    42
            );

            PdfWriter.getInstance(document, output);
            document.open();

            // 1. Ministry header, report details and financial summary.
            addCover(document, report);

            // 2. Transaction details with running balances.
            addTransactions(document, report);

            // 3. Supporting evidence flows naturally after transactions.
            addEvidenceAppendix(document, report, evidence);

            // 4. Report footnote and signatories.
            addNotesAndSignoff(document, report);

            document.close();

            return output.toByteArray();

        } catch (RuntimeException exception) {
            throw new IOException(
                    "Unable to generate the report PDF.",
                    exception
            );
        }
    }

    // =========================================================
    // REPORT HEADER AND FINANCIAL SUMMARY
    // =========================================================

    private void addCover(
            Document document,
            ReportSnapshot report
    ) throws DocumentException, IOException {

        byte[] logoBytes;

        try (InputStream logoStream =
                     ReportPdfService.class.getResourceAsStream(
                             "/static/hhm-logo.jpg"
                     )) {

            if (logoStream == null) {
                throw new IOException(
                        "HHM logo not found. Expected: "
                                + "src/main/resources/static/hhm-logo.jpg"
                );
            }

            logoBytes = logoStream.readAllBytes();
        }

        Image logo = Image.getInstance(logoBytes);
        logo.scaleToFit(52, 52);

        ReportDetails details = report.reportDetails();

        PdfPTable header = new PdfPTable(2);
        header.setWidthPercentage(100);
        header.setWidths(new float[]{1f, 6.5f});
        header.setSpacingAfter(4);

        PdfPCell logoCell = new PdfPCell();
        logoCell.setBorder(Rectangle.NO_BORDER);
        logoCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        logoCell.setHorizontalAlignment(Element.ALIGN_CENTER);
        logoCell.setPadding(3);
        logoCell.addElement(logo);

        header.addCell(logoCell);

        PdfPCell ministryCell = new PdfPCell();
        ministryCell.setBorder(Rectangle.NO_BORDER);
        ministryCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        ministryCell.setHorizontalAlignment(Element.ALIGN_LEFT);
        ministryCell.setPadding(4);

        Paragraph ministryName = new Paragraph(
                valueOrDash(report.ministryName()),
                MINISTRY
        );

        ministryName.setSpacingAfter(2);
        ministryCell.addElement(ministryName);

        if (details != null) {

            addContactLine(
                    ministryCell,
                    "Postal address: ",
                    details.postalAddress()
            );

            addContactLine(
                    ministryCell,
                    "Telephone: ",
                    details.telephone()
            );

            addContactLine(
                    ministryCell,
                    "Email: ",
                    details.email()
            );

            addContactLine(
                    ministryCell,
                    "Website: ",
                    details.website()
            );
        }

        header.addCell(ministryCell);

        document.add(header);

        addAccentRule(document);

        Paragraph title = new Paragraph(
                "MONTHLY FINANCIAL REPORT",
                TITLE
        );

        title.setAlignment(Element.ALIGN_CENTER);
        title.setSpacingBefore(2);
        title.setSpacingAfter(2);

        document.add(title);

        String monthName = Month.of(report.month())
                .getDisplayName(TextStyle.FULL, Locale.ENGLISH);

        Paragraph period = new Paragraph(
                monthName + " " + report.year(),
                new Font(Font.HELVETICA, 11, Font.BOLD, MUTED)
        );

        period.setAlignment(Element.ALIGN_CENTER);
        period.setSpacingAfter(2);

        document.add(period);

        Paragraph generated = new Paragraph(
                "Generated: " + valueOrDash(report.generatedAt()),
                SMALL
        );

        generated.setAlignment(Element.ALIGN_CENTER);
        generated.setSpacingAfter(4);

        document.add(generated);

        if (details != null) {
            addReportRecipientInformation(document, details);
        }

        addFinancialSummary(document, report, details);
    }

    private void addContactLine(
            PdfPCell cell,
            String label,
            String value
    ) {

        if (value == null || value.isBlank()) {
            return;
        }

        Paragraph paragraph = new Paragraph(
                label + value.trim(),
                CONTACT
        );

        paragraph.setSpacingAfter(1);

        cell.addElement(paragraph);
    }

    private void addAccentRule(
            Document document
    ) throws DocumentException {

        PdfPTable rule = new PdfPTable(1);
        rule.setWidthPercentage(100);
        rule.setSpacingAfter(4);

        PdfPCell cell = new PdfPCell(new Phrase(" "));
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setBackgroundColor(ORANGE);
        cell.setFixedHeight(2);

        rule.addCell(cell);

        document.add(rule);
    }

    /**
     * Displays the reference and preparation date together,
     * followed by the recipient in the September report style.
     */
    private void addReportRecipientInformation(
            Document document,
            ReportDetails details
    ) throws DocumentException {

        PdfPTable meta = new PdfPTable(2);
        meta.setWidthPercentage(100);
        meta.setWidths(new float[]{1f, 1f});
        meta.setSpacingBefore(3);
        meta.setSpacingAfter(4);

        PdfPCell referenceCell = new PdfPCell(
                new Phrase(
                        "REF: " + valueOrDash(details.referenceNumber()),
                        META_FONT
                )
        );

        referenceCell.setBorder(Rectangle.NO_BORDER);
        referenceCell.setPadding(0);
        referenceCell.setHorizontalAlignment(Element.ALIGN_LEFT);

        meta.addCell(referenceCell);

        PdfPCell dateCell = new PdfPCell(
                new Phrase(
                        formatDate(details.preparationDate())
                                .toUpperCase(Locale.ENGLISH),
                        META_FONT
                )
        );

        dateCell.setBorder(Rectangle.NO_BORDER);
        dateCell.setPadding(0);
        dateCell.setHorizontalAlignment(Element.ALIGN_RIGHT);

        meta.addCell(dateCell);

        document.add(meta);

        Paragraph recipient = new Paragraph();
        recipient.setLeading(12);
        recipient.setSpacingBefore(0);
        recipient.setSpacingAfter(SECTION_GAP);

        recipient.add(
                new Phrase(
                        normalizeDesignation(details.recipientDesignation()),
                        RECIPIENT_FONT
                )
        );

        recipient.add(Chunk.NEWLINE);

        recipient.add(
                new Phrase(
                        valueOrDash(details.recipientName())
                                .toUpperCase(Locale.ENGLISH),
                        RECIPIENT_FONT
                )
        );

        document.add(recipient);
    }

    private static String normalizeDesignation(String designation) {

        if (designation == null || designation.isBlank()) {
            return "TO:";
        }

        String value = designation.trim()
                .toUpperCase(Locale.ENGLISH);

        if (value.startsWith("TO:")) {
            return value;
        }

        if (!value.startsWith("THE ")) {
            value = "THE " + value;
        }

        return "TO: " + value;
    }

    private void addFinancialSummary(
            Document document,
            ReportSnapshot report,
            ReportDetails details
    ) throws DocumentException {

        document.add(sectionTitle("Financial summary"));

        PdfPTable summary = new PdfPTable(2);
        summary.setWidthPercentage(100);
        summary.setWidths(new float[]{1.8f, 1f});
        summary.setSpacingAfter(5);

        addSummaryRow(
                summary,
                "Opening balance",
                formatMoney(report.openingBalance(), report.currency()),
                false
        );

        addSummaryRow(
                summary,
                "Total income",
                formatMoney(report.totalIncome(), report.currency()),
                false
        );

        addSummaryRow(
                summary,
                "Total expenditure",
                formatMoney(report.totalExpenditure(), report.currency()),
                false
        );

        addSummaryRow(
                summary,
                "Calculated closing balance",
                formatMoney(report.closingBalance(), report.currency()),
                true
        );

        if (details != null) {

            addSummaryRow(
                    summary,
                    "Actual bank balance",
                    formatMoney(
                            details.actualBankBalance(),
                            report.currency()
                    ),
                    true
            );

            addSummaryRow(
                    summary,
                    "Bank balance date",
                    formatDate(details.bankBalanceDate()),
                    false
            );
        }

        document.add(summary);
    }

    // =========================================================
    // TRANSACTION TABLE
    // =========================================================

    /**
     * Six-column transaction table:
     *
     * Date | Reference | Description | Type | Amount | Running Balance
     *
     * Category and Evidence columns are intentionally removed.
     */
    private void addTransactions(
            Document document,
            ReportSnapshot report
    ) throws DocumentException {

        document.add(sectionTitle("Transaction details"));

        PdfPTable table = new PdfPTable(6);

        table.setWidthPercentage(100);

        table.setWidths(new float[]{
                1.15f,
                1.2f,
                2.6f,
                1.05f,
                1.4f,
                1.6f
        });

        table.setHeaderRows(1);
        table.setSplitRows(true);
        table.setSplitLate(false);

        // Evidence heading controls the gap after this table.
        table.setSpacingAfter(0);

        addHeader(
                table,
                "Date",
                "Reference",
                "Description",
                "Type",
                "Amount (" + valueOrDash(report.currency()) + ")",
                "Running balance (" + valueOrDash(report.currency()) + ")"
        );

        List<ReportTransaction> transactions = report.transactions();

        BigDecimal runningBalance = report.openingBalance() == null
                ? BigDecimal.ZERO
                : report.openingBalance();

        for (int index = 0; index < transactions.size(); index++) {

            ReportTransaction transaction = transactions.get(index);

            Color rowColor = index % 2 == 0
                    ? Color.WHITE
                    : ALTERNATE_ROW;

            BigDecimal amount = transaction.amount() == null
                    ? BigDecimal.ZERO
                    : transaction.amount();

            String transactionType;

            if (transaction.type() == TransactionType.INCOME) {

                transactionType = "Income";
                runningBalance = runningBalance.add(amount);

            } else {

                transactionType = "Expenditure";
                runningBalance = runningBalance.subtract(amount);
            }

            addTransactionCell(
                    table,
                    transaction.txDate(),
                    TABLE_BODY,
                    Element.ALIGN_LEFT,
                    rowColor
            );

            addTransactionCell(
                    table,
                    valueOrEmpty(transaction.referenceNo()),
                    TABLE_BODY,
                    Element.ALIGN_LEFT,
                    rowColor
            );

            addTransactionCell(
                    table,
                    transaction.description(),
                    TABLE_BODY,
                    Element.ALIGN_LEFT,
                    rowColor
            );

            addTransactionCell(
                    table,
                    transactionType,
                    TABLE_BODY,
                    Element.ALIGN_LEFT,
                    rowColor
            );

            addTransactionCell(
                    table,
                    formatMoney(amount, report.currency()),
                    TABLE_BODY,
                    Element.ALIGN_RIGHT,
                    rowColor
            );

            addTransactionCell(
                    table,
                    formatMoney(runningBalance, report.currency()),
                    RUNNING_BALANCE,
                    Element.ALIGN_RIGHT,
                    rowColor
            );
        }

        if (transactions.isEmpty()) {

            PdfPCell empty = new PdfPCell(
                    new Phrase(
                            "No transactions for this period.",
                            TABLE_BODY
                    )
            );

            empty.setColspan(6);
            empty.setPadding(8);
            empty.setHorizontalAlignment(Element.ALIGN_CENTER);
            empty.setBorderColor(BORDER);

            table.addCell(empty);
        }

        document.add(table);
    }

    private void addTransactionCell(
            PdfPTable table,
            String value,
            Font font,
            int alignment,
            Color background
    ) {

        PdfPCell cell = new PdfPCell(
                new Phrase(value == null ? "" : value, font)
        );

        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(5);
        cell.setBackgroundColor(background);
        cell.setBorderColor(BORDER);

        table.addCell(cell);
    }

    // =========================================================
    // SUPPORTING EVIDENCE
    // =========================================================

    private void addEvidenceAppendix(
            Document document,
            ReportSnapshot report,
            Map<Long, AttachmentContent> evidence
    ) throws DocumentException, IOException {

        if (report.attachments() == null
                || report.attachments().isEmpty()) {
            return;
        }

        /*
         * A single visible section heading.
         * 36pt gives approximately three lines of space above it.
         *
         * No new page is forced here. Evidence uses the remaining
         * space after the transaction table whenever possible.
         */
        Paragraph heading = new Paragraph(
                "Supporting evidence",
                HEADING
        );

        heading.setLeading(14);
        heading.setSpacingBefore(EVIDENCE_HEADING_TOP_SPACE);
        heading.setSpacingAfter(EVIDENCE_DESCRIPTION_GAP);

        document.add(heading);

        List<EvidenceImage> smallImages = new ArrayList<>(4);

        for (EvidenceReference attachment : report.attachments()) {

            AttachmentContent content = evidence.get(attachment.id());

            if (content == null) {
                throw new IOException(
                        "Evidence file is unavailable: "
                                + attachment.originalFilename()
                );
            }

            String description = evidenceLabel(attachment);

            String mimeType = attachment.mimeType() == null
                    ? ""
                    : attachment.mimeType().toLowerCase(Locale.ROOT);

            if (mimeType.startsWith("image/")) {

                Image image = Image.getInstance(content.contents());

                if (isSmallEvidenceImage(image)) {

                    image.scaleToFit(
                            SMALL_IMAGE_WIDTH,
                            SMALL_IMAGE_HEIGHT
                    );

                    smallImages.add(
                            new EvidenceImage(description, image)
                    );

                    if (smallImages.size() == 4) {
                        addSmallImageGrid(document, smallImages);
                        smallImages.clear();
                    }

                } else {

                    addSmallImageGrid(document, smallImages);
                    smallImages.clear();

                    addImageEvidence(
                            document,
                            description,
                            image
                    );
                }

            } else if ("application/pdf".equals(mimeType)) {

                addSmallImageGrid(document, smallImages);
                smallImages.clear();

                addPdfEvidence(
                        document,
                        description,
                        content.contents()
                );

            } else {

                addSmallImageGrid(document, smallImages);
                smallImages.clear();

                addOtherEvidence(document, description);
            }
        }

        addSmallImageGrid(document, smallImages);
    }

    private static boolean isSmallEvidenceImage(Image image) {

        return image.getScaledWidth() <= 900f
                && image.getScaledHeight() <= 700f;
    }

    /**
     * Displays up to four small evidence images in two columns.
     *
     * Each description appears directly above its corresponding
     * image, with consistent spacing.
     */
    private void addSmallImageGrid(
            Document document,
            List<EvidenceImage> images
    ) throws DocumentException {

        if (images == null || images.isEmpty()) {
            return;
        }

        PdfPTable grid = new PdfPTable(2);

        grid.setWidthPercentage(100);
        grid.setWidths(new float[]{1f, 1f});
        grid.setHorizontalAlignment(Element.ALIGN_LEFT);
        grid.setSplitRows(false);
        grid.setKeepTogether(true);
        grid.setSpacingAfter(EVIDENCE_GAP);

        for (EvidenceImage item : images) {

            PdfPCell cell = new PdfPCell();

            cell.setBorder(Rectangle.NO_BORDER);
            cell.setPadding(3);
            cell.setHorizontalAlignment(Element.ALIGN_LEFT);
            cell.setVerticalAlignment(Element.ALIGN_TOP);

            Paragraph description = new Paragraph(
                    item.description(),
                    EVIDENCE_LABEL
            );

            description.setLeading(10);
            description.setSpacingBefore(0);
            description.setSpacingAfter(EVIDENCE_DESCRIPTION_GAP);

            cell.addElement(description);

            Image image = item.image();
            image.setAlignment(Element.ALIGN_LEFT);

            cell.addElement(image);

            grid.addCell(cell);
        }

        // Keep the last image in the left column if the count is odd.
        if (images.size() % 2 != 0) {

            PdfPCell emptyCell = new PdfPCell();

            emptyCell.setBorder(Rectangle.NO_BORDER);
            emptyCell.setPadding(3);

            grid.addCell(emptyCell);
        }

        document.add(grid);
    }

    private void addImageEvidence(
            Document document,
            String description,
            Image image
    ) throws DocumentException {

        scaleImageDown(
                image,
                LARGE_IMAGE_WIDTH,
                LARGE_IMAGE_HEIGHT
        );

        addEvidenceBlock(
                document,
                description,
                image
        );
    }

    /**
     * Renders PDF evidence into the main report.
     * Each source page retains its own dimensions and aspect ratio.
     */
    private void addPdfEvidence(
            Document document,
            String description,
            byte[] contents
    ) throws IOException, DocumentException {

        try (PDDocument source = Loader.loadPDF(contents)) {

            PDFRenderer renderer = new PDFRenderer(source);

            int totalPages = source.getNumberOfPages();

            for (int pageIndex = 0; pageIndex < totalPages; pageIndex++) {

                BufferedImage renderedPage =
                        renderer.renderImageWithDPI(pageIndex, 180);

                try {

                    byte[] imageBytes;

                    try (ByteArrayOutputStream imageOutput =
                                 new ByteArrayOutputStream()) {

                        boolean written = ImageIO.write(
                                renderedPage,
                                "png",
                                imageOutput
                        );

                        if (!written) {
                            throw new IOException(
                                    "Unable to render PDF evidence: "
                                            + description
                            );
                        }

                        imageBytes = imageOutput.toByteArray();
                    }

                    Image pageImage = Image.getInstance(imageBytes);

                    scaleImageDown(
                            pageImage,
                            PDF_EVIDENCE_WIDTH,
                            PDF_EVIDENCE_HEIGHT
                    );

                    String pageDescription = description
                            + " (page "
                            + (pageIndex + 1)
                            + " of "
                            + totalPages
                            + ")";

                    addEvidenceBlock(
                            document,
                            pageDescription,
                            pageImage
                    );

                } finally {
                    renderedPage.flush();
                }
            }
        }
    }

    /**
     * Keeps the description and image together in one block.
     * The description and image both start from the left.
     */
    private void addEvidenceBlock(
            Document document,
            String description,
            Image image
    ) throws DocumentException {

        PdfPTable block = new PdfPTable(1);

        block.setWidthPercentage(100);
        block.setHorizontalAlignment(Element.ALIGN_LEFT);
        block.setKeepTogether(true);
        block.setSplitRows(false);
        block.setSpacingAfter(EVIDENCE_GAP);

        PdfPCell cell = new PdfPCell();

        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(0);
        cell.setHorizontalAlignment(Element.ALIGN_LEFT);

        Paragraph caption = new Paragraph(
                description,
                EVIDENCE_LABEL
        );

        caption.setLeading(10);
        caption.setSpacingBefore(0);
        caption.setSpacingAfter(EVIDENCE_DESCRIPTION_GAP);

        cell.addElement(caption);

        image.setAlignment(Element.ALIGN_LEFT);

        cell.addElement(image);

        block.addCell(cell);

        document.add(block);
    }

    private void addOtherEvidence(
            Document document,
            String description
    ) throws DocumentException {

        Paragraph paragraph = new Paragraph(
                description,
                EVIDENCE_NOTE
        );

        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(EVIDENCE_GAP);

        document.add(paragraph);
    }

    private static void scaleImageDown(
            Image image,
            float maximumWidth,
            float maximumHeight
    ) {

        float originalWidth = image.getScaledWidth();
        float originalHeight = image.getScaledHeight();

        if (originalWidth <= 0 || originalHeight <= 0) {
            return;
        }

        float widthScale = maximumWidth / originalWidth;
        float heightScale = maximumHeight / originalHeight;

        float scale = Math.min(
                1f,
                Math.min(widthScale, heightScale)
        );

        if (scale < 1f) {
            image.scalePercent(scale * 100f);
        }
    }

    // =========================================================
    // REPORT FOOTNOTE AND SIGNATORIES
    // =========================================================

    private void addNotesAndSignoff(
            Document document,
            ReportSnapshot report
    ) throws DocumentException {

        document.add(sectionTitle("Report footnote"));

        addNarrative(document, report.notes());

        document.add(sectionTitle("Report signatories"));

        PdfPTable signoff = new PdfPTable(3);

        signoff.setWidthPercentage(100);
        signoff.setWidths(new float[]{1f, 1f, 1f});
        signoff.setSpacingBefore(0);
        signoff.setSplitRows(false);
        signoff.setKeepTogether(true);

        addSignoffCell(
                signoff,
                "REPORT PREPARED BY",
                report.reportedBy()
        );

        addSignoffCell(
                signoff,
                "REPORT RECEIVED AND SIGNED BY",
                report.signedBy()
        );

        addSignoffCell(
                signoff,
                "APPROVED BY",
                report.approvedBy()
        );

        document.add(signoff);
    }

    private void addNarrative(
            Document document,
            String notes
    ) throws DocumentException {

        if (notes == null || notes.isBlank()) {

            Paragraph empty = new Paragraph(
                    "No report footnote was provided.",
                    BODY
            );

            empty.setLeading(13);
            empty.setSpacingAfter(5);

            document.add(empty);
            return;
        }

        String normalized = notes
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .trim();

        String[] paragraphs = normalized.split("\\n\\s*\\n");

        for (String text : paragraphs) {

            String paragraphText = text
                    .replaceAll("\\s*\\n\\s*", " ")
                    .trim();

            if (paragraphText.isBlank()) {
                continue;
            }

            Paragraph paragraph = new Paragraph(
                    paragraphText,
                    BODY
            );

            paragraph.setLeading(13);
            paragraph.setAlignment(Element.ALIGN_LEFT);
            paragraph.setSpacingBefore(0);
            paragraph.setSpacingAfter(5);

            document.add(paragraph);
        }
    }

    // =========================================================
    // FADED PAGE FOOTER
    // =========================================================

    private void addContinuousPageNumbers(
            PDDocument document
    ) throws IOException {

        int totalPages = document.getNumberOfPages();

        PDType1Font font = new PDType1Font(
                Standard14Fonts.FontName.HELVETICA
        );

        float fontSize = 8f;

        PDExtendedGraphicsState fadedState =
                new PDExtendedGraphicsState();

        fadedState.setNonStrokingAlphaConstant(0.35f);

        for (int index = 0; index < totalPages; index++) {

            PDPage page = document.getPage(index);

            PDRectangle pageSize = page.getMediaBox();

            String text = "Page " + (index + 1)
                    + " of " + totalPages;

            float textWidth = font.getStringWidth(text)
                    / 1000 * fontSize;

            float x = pageSize.getLowerLeftX()
                    + (pageSize.getWidth() - textWidth) / 2;

            float y = pageSize.getLowerLeftY() + 20;

            try (PDPageContentStream content =
                         new PDPageContentStream(
                                 document,
                                 page,
                                 AppendMode.APPEND,
                                 true,
                                 true
                         )) {

                content.setGraphicsStateParameters(fadedState);

                content.setNonStrokingColor(
                        new Color(155, 164, 176)
                );

                content.beginText();
                content.setFont(font, fontSize);
                content.newLineAtOffset(x, y);
                content.showText(text);
                content.endText();
            }
        }
    }

    // =========================================================
    // TABLE AND LAYOUT HELPERS
    // =========================================================

    private static Paragraph sectionTitle(String value) {

        Paragraph heading = new Paragraph(value, HEADING);

        heading.setLeading(13);
        heading.setSpacingBefore(7);
        heading.setSpacingAfter(SECTION_GAP);

        return heading;
    }

    private static void addSummaryRow(
            PdfPTable table,
            String label,
            String value,
            boolean emphasized
    ) {

        Color background = emphasized
                ? PALE_ORANGE
                : LIGHT;

        Font labelFont = emphasized
                ? new Font(Font.HELVETICA, 8.5f, Font.BOLD, NAVY)
                : BODY;

        Font valueFont = emphasized
                ? new Font(Font.HELVETICA, 9, Font.BOLD, NAVY)
                : BODY;

        PdfPCell labelCell = cell(
                label,
                labelFont,
                Element.ALIGN_LEFT
        );

        labelCell.setBackgroundColor(background);

        table.addCell(labelCell);

        PdfPCell valueCell = cell(
                value,
                valueFont,
                Element.ALIGN_RIGHT
        );

        valueCell.setBackgroundColor(background);

        table.addCell(valueCell);
    }

    private static void addHeader(
            PdfPTable table,
            String... labels
    ) {

        for (String label : labels) {

            PdfPCell header = cell(
                    label,
                    TABLE_HEADER,
                    Element.ALIGN_LEFT
            );

            header.setBackgroundColor(NAVY);
            header.setPadding(6);
            header.setVerticalAlignment(Element.ALIGN_MIDDLE);

            table.addCell(header);
        }
    }

    private static PdfPCell cell(
            String value,
            Font font,
            int alignment
    ) {

        PdfPCell cell = new PdfPCell(
                new Phrase(valueOrDash(value), font)
        );

        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(4);
        cell.setBorderColor(BORDER);

        return cell;
    }

    private static void addSignoffCell(
            PdfPTable table,
            String label,
            String name
    ) {

        PdfPCell cell = new PdfPCell();

        cell.setBorder(Rectangle.BOX);
        cell.setBorderColor(BORDER);
        cell.setPadding(8);
        cell.setMinimumHeight(75);
        cell.setVerticalAlignment(Element.ALIGN_TOP);

        Paragraph heading = new Paragraph(
                label,
                SIGNOFF_LABEL
        );

        heading.setSpacingAfter(8);

        cell.addElement(heading);

        Paragraph signer = new Paragraph(
                valueOrDash(name),
                BODY
        );

        signer.setSpacingAfter(10);

        cell.addElement(signer);

        cell.addElement(
                new Paragraph("Signature", SMALL)
        );

        table.addCell(cell);
    }

    // =========================================================
    // EVIDENCE DESCRIPTION
    // =========================================================

    private static String evidenceLabel(
            EvidenceReference attachment
    ) {

        String transaction;

        if (attachment.transactionDescription() == null
                || attachment.transactionDescription().isBlank()) {

            transaction = "General report evidence";

        } else {

            transaction = "Transaction: "
                    + attachment.transactionDescription();

            if (attachment.transactionReference() != null
                    && !attachment.transactionReference().isBlank()) {

                transaction += " ("
                        + attachment.transactionReference()
                        + ")";
            }
        }

        String caption = attachment.caption() == null
                || attachment.caption().isBlank()
                ? ""
                : " - " + attachment.caption();

        String filename = attachment.originalFilename() == null
                || attachment.originalFilename().isBlank()
                ? ""
                : " - " + attachment.originalFilename();

        return transaction + caption + filename;
    }

    // =========================================================
    // VALUE FORMATTING
    // =========================================================

    private static String formatMoney(
            BigDecimal value,
            String currency
    ) {

        NumberFormat formatter =
                NumberFormat.getNumberInstance(Locale.US);

        formatter.setMinimumFractionDigits(2);
        formatter.setMaximumFractionDigits(2);
        formatter.setRoundingMode(RoundingMode.HALF_UP);

        String currencyCode = currency == null || currency.isBlank()
                ? "KES"
                : currency.trim().toUpperCase(Locale.ROOT);

        return currencyCode + " " + formatter.format(
                value == null ? BigDecimal.ZERO : value
        );
    }

    private static String formatDate(LocalDate date) {

        return date == null
                ? "—"
                : date.format(REPORT_DATE_FORMAT);
    }

    private static String valueOrDash(String value) {

        return value == null || value.isBlank()
                ? "—"
                : value.trim();
    }

    private static String valueOrEmpty(String value) {

        return value == null || value.isBlank()
                ? ""
                : value.trim();
    }
}
