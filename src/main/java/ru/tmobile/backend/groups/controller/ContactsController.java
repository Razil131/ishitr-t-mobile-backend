package ru.tmobile.backend.groups.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;
import ru.tmobile.backend.auth.security.AuthContext;
import ru.tmobile.backend.exception.AuthenticationException;
import ru.tmobile.backend.groups.dto.Contact;
import ru.tmobile.backend.groups.dto.ContactsResponse;
import ru.tmobile.backend.groups.entity.GroupMemberEntity.MemberStatus;
import ru.tmobile.backend.groups.repository.GroupMemberRepository;
import ru.tmobile.backend.users.entity.UserEntity;
import ru.tmobile.backend.users.repository.UserRepository;

@RestController
@RequestMapping("/api/v1/contacts")
@RequiredArgsConstructor
public class ContactsController {

    private final GroupMemberRepository memberRepository;
    private final UserRepository userRepository;

    @GetMapping
    public ContactsResponse getContacts() {
        Long callerId = AuthContext.getUserId();
        if (callerId == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "User not authenticated");
        }

        List<Long> busyUserIds = memberRepository.findUserIdsByStatus(MemberStatus.ACTIVE);
        List<Contact> contacts = userRepository.findAll().stream()
            .filter(user -> !busyUserIds.contains(user.getId()))
            .filter(user -> !user.getId().equals(callerId))
            .map(this::toContact)
            .toList();
        return new ContactsResponse(contacts);
    }

    private Contact toContact(UserEntity user) {
        return new Contact(user.getId(), user.getPhoneNumber(), user.getName());
    }
}
