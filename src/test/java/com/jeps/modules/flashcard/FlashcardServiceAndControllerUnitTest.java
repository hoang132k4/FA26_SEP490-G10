package com.jeps.modules.flashcard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.flashcard.controller.FlashcardController;
import com.jeps.modules.flashcard.dto.FlashcardRequest;
import com.jeps.modules.flashcard.dto.FlashcardReviewRequest;
import com.jeps.modules.flashcard.entity.Flashcard;
import com.jeps.modules.flashcard.repository.FlashcardRepository;
import com.jeps.modules.flashcard.service.FlashcardServiceImpl;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FlashcardServiceAndControllerUnitTest {

        c
        ic
             
                                                  
             
                                      

                                    
                                    
                                  
                                   
        

                   
                      
                
                
                     
                        
                        (flashcar
                                                    
                                        
                

                                        
                                
                                                
                                        
                                
                                
                                
                                      
                                                                        
                                
         

        
                                                
                                                                        List.of(1L));
                                                
                                                
                                        
                                        

                                        
                
                                              
                                                
                                                                

                
                

                                                when(
                                                
         

             
                                    when(flashcardRep
                                        
                
                                  
                                                                .extracting(e.isEqualTo(HttpStatu

                
                                                .isInstanceOf
                                                .extracting
                                        DDEN);

        // Unauthenticated -> 401

        w
                    var req=

        FlashcardReq
                        assertThat(flashcardController.editSubmit(2L, req,
                                        new BeanPropertyBindingResult(req, "flashcardRequest"),
                                        auth, new ExtendedModelMap(), new RedirectAttributesModelMap())

                        assertThat(flashcardController.delete(2L, auth, new Redire
                                ctAttributesModelMap()))
                                        .isEqualTo("redirect:/flashcards");

                        // Review AJAX
                        var rev = new FlashcardReviewRequest(2L, "MASTERED");

                }
