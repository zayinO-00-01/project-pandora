package com.projectpandora.api.label;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.user.OrganizationGuard;
import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeletedLabelCleanup implements ApplicationRunner {
    private final JdbcTemplate db;private final ObjectMapper json;private final OrganizationGuard guard;
    public DeletedLabelCleanup(JdbcTemplate db,ObjectMapper json,OrganizationGuard guard){this.db=db;this.json=json;this.guard=guard;}
    @Override @Transactional public void run(ApplicationArguments args){
        if (args != null && args.containsOption("seed-phase2-demo")) return;
        guard.lock();
        clearReferences();
    }
    @Transactional public void clearReferences() {
        var removed=new HashSet<>(db.queryForList("select id from work_labels where active=false",Long.class));
        if(removed.isEmpty())return;
        db.update("update dispatch_tasks set label_id=null,version=version+1 where label_id in (select id from work_labels where active=false)");
        db.update("update work_logs set label_id=null,revision=revision+1 where label_id in (select id from work_labels where active=false)");
        db.query("select kind,content_id,label_ids from content_label_sets",rs->{
            try {
                var before=Arrays.asList(json.readValue(rs.getString("label_ids"),Long[].class));
                var after=before.stream().filter(id->!removed.contains(id)).toList();
                if(!before.equals(after))db.update("update content_label_sets set label_ids=? where kind=? and content_id=?",json.writeValueAsString(after),rs.getString("kind"),rs.getLong("content_id"));
            }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("标签关联记录无效",e);}
        });
    }
}
