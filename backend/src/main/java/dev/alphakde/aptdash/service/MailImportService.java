package dev.alphakde.aptdash.service;

import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.search.AndTerm;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.FromStringTerm;
import jakarta.mail.search.ReceivedDateTerm;
import jakarta.mail.search.SearchTerm;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Reads StreetEasy / Zillow alert emails from Gmail over IMAP, read-only. */
@Service
public class MailImportService {
    private final ListingEmailParser parser;
    private final String user;
    private final String appPassword;
    private final String host;

    public MailImportService(ListingEmailParser parser,
                             @Value("${aptdash.gmail.user:}") String user,
                             @Value("${aptdash.gmail.app-password:}") String appPassword,
                             @Value("${aptdash.gmail.host:imap.gmail.com}") String host) {
        this.parser = parser;
        this.user = user;
        this.appPassword = appPassword;
        this.host = host;
    }

    public boolean configured() {
        return !user.isBlank() && !appPassword.isBlank();
    }

    public List<ListingEmailParser.ParsedListing> fetch(LocalDate since) throws MessagingException {
        if (!configured()) throw new IllegalStateException("Set GMAIL_USER and GMAIL_APP_PASSWORD");
        Properties props = new Properties();
        props.put("mail.store.protocol", "imaps");
        Store store = Session.getInstance(props).getStore("imaps");
        store.connect(host, user, appPassword);
        try {
            Folder inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);
            Date from = Date.from(since.atStartOfDay(ZoneId.of("America/New_York")).toInstant());
            List<ListingEmailParser.ParsedListing> out = new ArrayList<>();
            for (String sender : List.of("streeteasy.com", "zillow.com")) {
                SearchTerm term = new AndTerm(new FromStringTerm(sender), new ReceivedDateTerm(ComparisonTerm.GE, from));
                for (Message m : inbox.search(term)) out.addAll(parser.parseMessage(m));
            }
            inbox.close(false);
            return out;
        } finally {
            store.close();
        }
    }
}
